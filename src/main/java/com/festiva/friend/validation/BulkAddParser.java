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
import java.util.stream.Collectors;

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

        // Only the CSV reader knows whether a blank line belongs to a quoted field.
        String csvContent = lines.stream().filter(java.util.Objects::nonNull).collect(Collectors.joining("\n"));
        CSVFormat format = CSVFormat.DEFAULT.builder().setTrim(true).build();
        try (CSVParser parser = CSVParser.parse(csvContent, format)) {
            var records = new ArrayList<CSVRecord>();
            int count = 0;
            boolean first = true;
            for (CSVRecord record : parser) {
                if (record.size() == 1 && record.get(0).isBlank()) continue;
                boolean header = first && looksLikeHeader(record);
                first = false;
                if (header) continue;
                if (++count <= MAX_ENTRIES) records.add(record);
            }
            if (count == 0) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_NO_DATA));
                return new ParseResult(valid, errors, true);
            }
            if (count > MAX_ENTRIES) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_TOO_MANY, count, MAX_ENTRIES, MAX_ENTRIES));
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

        String name = record.get(0);
        String dateStr = record.get(1);
        String relStr = record.size() > 2 ? record.get(2) : "";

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

    private static boolean looksLikeHeader(CSVRecord row) {
        return (row.size() == 2 || row.size() == 3 && row.get(2).equalsIgnoreCase("relationship"))
                && row.get(0).equalsIgnoreCase("name")
                && (row.get(1).equalsIgnoreCase("birthday") || row.get(1).equalsIgnoreCase("date"));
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
