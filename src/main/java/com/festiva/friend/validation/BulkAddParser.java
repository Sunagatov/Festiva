package com.festiva.friend.validation;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.util.HtmlEscaper;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.time.DateTimeException;
import java.time.MonthDay;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class BulkAddParser {

    public static final int MAX_ENTRIES = 50;
    private static final DateTimeFormatter FMT = new java.time.format.DateTimeFormatterBuilder()
            .appendPattern("dd.MM.yyyy").parseDefaulting(java.time.temporal.ChronoField.ERA, 1)
            .toFormatter(Locale.ROOT).withResolverStyle(java.time.format.ResolverStyle.STRICT);

    private BulkAddParser() {}

    public record ParseResult(List<Friend> valid, List<String> errors, boolean noData) {}

    private record DateParseResult(Integer year, int month, int day) {}

    public static ParseResult parse(List<String> lines, Set<String> existingNames, Lang lang, LocalDate today) {
        List<Friend> valid = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<String> seenInBatch = new HashSet<>();

        List<String> nonBlankLines = lines.stream()
                .filter(line -> line != null && !line.trim().isEmpty())
                .toList();

        if (nonBlankLines.isEmpty()) {
            errors.add(Messages.get(lang, Messages.BULK_ERROR_NO_DATA));
            return new ParseResult(valid, errors, true);
        }

        boolean hasHeader = looksLikeHeader(nonBlankLines.getFirst());

        String csvContent = String.join("\n", nonBlankLines);

        CSVFormat.Builder formatBuilder = CSVFormat.DEFAULT.builder()
                .setIgnoreHeaderCase(true)
                .setTrim(true)
                .setAllowMissingColumnNames(true);

        if (hasHeader) {
            formatBuilder.setHeader().setSkipHeaderRecord(true);
        }

        try (CSVParser parser = CSVParser.parse(new StringReader(csvContent), formatBuilder.build())) {
            List<CSVRecord> records = parser.getRecords();
            if (records.isEmpty()) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_NO_DATA));
                return new ParseResult(valid, errors, true);
            }

            if (records.size() > MAX_ENTRIES) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_TOO_MANY, records.size(), MAX_ENTRIES, MAX_ENTRIES));
                records = records.subList(0, MAX_ENTRIES);
            }

            for (int i = 0; i < records.size(); i++) {
                parseRow(records.get(i), i + 1, existingNames, seenInBatch, lang, today, valid, errors);
            }
        } catch (IOException | UncheckedIOException e) {
            errors.add(Messages.get(lang, "bulk_invalid_csv"));
        }

        return new ParseResult(valid, errors, false);
    }

    private static void parseRow(CSVRecord record, int lineNum, Set<String> existingNames,
                                 Set<String> seenInBatch, Lang lang, LocalDate today,
                                 List<Friend> valid, List<String> errors) {
        if (record.size() < 2 || record.size() > 3) {
            errors.add(Messages.get(lang, Messages.BULK_ERROR_FORMAT, lineNum));
            return;
        }

        String name = record.get(0) != null ? record.get(0).trim() : "";
        String dateStr = record.get(1) != null ? record.get(1).trim() : "";
        String relStr = record.size() > 2 && record.get(2) != null ? record.get(2).trim() : "";

        String nameError = validateName(name, lineNum, existingNames, seenInBatch, lang);
        if (nameError != null) {
            errors.add(nameError);
            return;
        }

        DateParseResult dateResult = parseDate(dateStr, name, lineNum, lang, today, errors);
        if (dateResult == null) {
            return;
        }

        Friend friend = new Friend(name, dateResult.year(), dateResult.month(), dateResult.day());
        try {
            if (relStr.startsWith("custom:")) friend.setCustomRelationship(relStr.substring("custom:".length()));
            else if (!relStr.isBlank()) friend.setRelationship(Relationship.valueOf(relStr.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            errors.add(Messages.get(lang, Messages.BULK_ERROR_RELATIONSHIP_INVALID, lineNum,
                    display(name), display(relStr)));
            return;
        }
        seenInBatch.add(Friend.normalizeName(name));
        valid.add(friend);
    }

    private static boolean looksLikeHeader(String line) {
        return line != null && line.matches(
                "(?i)^\\s*\"?name\"?\\s*,\\s*\"?(birthday|date)\"?\\s*(,\\s*\"?relationship\"?\\s*)?$");
    }

    private static String validateName(String name, int lineNum, Set<String> existingNames,
                                       Set<String> seenInBatch, Lang lang) {
        if (name.indexOf('\0') >= 0) {
            return Messages.get(lang, Messages.BULK_ERROR_FORMAT, lineNum);
        }
        if (name.isBlank()) {
            return Messages.get(lang, Messages.BULK_ERROR_NAME_EMPTY, lineNum);
        }
        if (name.length() > 100) {
            return Messages.get(lang, Messages.BULK_ERROR_NAME_LONG, lineNum);
        }
        String lower = Friend.normalizeName(name);
        if (existingNames.contains(lower)) {
            return Messages.get(lang, Messages.BULK_ERROR_EXISTS, lineNum, display(name));
        }
        if (seenInBatch.contains(lower)) {
            return Messages.get(lang, Messages.BULK_ERROR_DUPLICATE, lineNum, display(name));
        }
        return null;
    }

    private static DateParseResult parseDate(String dateStr, String name, int lineNum, Lang lang, LocalDate today, List<String> errors) {
        try {
            if (dateStr.matches("\\d{1,2}\\.\\d{1,2}\\.|\\d{2}\\.\\d{2}")) {
                String[] parts = dateStr.split("\\.");
                MonthDay birthday = MonthDay.of(Integer.parseInt(parts[1]), Integer.parseInt(parts[0]));
                return new DateParseResult(null, birthday.getMonthValue(), birthday.getDayOfMonth());
            }
            LocalDate date = LocalDate.parse(dateStr, FMT);
            if (date.isAfter(today)) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_DATE_FUTURE, lineNum, display(name)));
                return null;
            }
            return new DateParseResult(date.getYear(), date.getMonthValue(), date.getDayOfMonth());
        } catch (DateTimeException e) {
            errors.add(Messages.get(lang, Messages.BULK_ERROR_DATE_INVALID, lineNum,
                    display(name), display(dateStr)));
            return null;
        }
    }

    private static String display(String value) {
        String clipped = value.codePointCount(0, value.length()) <= 100 ? value : value.substring(0, value.offsetByCodePoints(0, 97)) + "…";
        return HtmlEscaper.escape(clipped);
    }
}
