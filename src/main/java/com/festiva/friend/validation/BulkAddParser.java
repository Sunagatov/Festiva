package com.festiva.friend.validation;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.util.HtmlEscaper;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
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
        } catch (IOException e) {
            errors.add(Messages.get(lang, Messages.BULK_ERROR_FORMAT, 0));
        }

        return new ParseResult(valid, errors, false);
    }

    private static void parseRow(CSVRecord record, int lineNum, Set<String> existingNames,
                                 Set<String> seenInBatch, Lang lang, LocalDate today,
                                 List<Friend> valid, List<String> errors) {
        if (record.size() < 2) {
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

        RelationshipParseResult relResult = parseRelationship(relStr, name, lineNum, lang);
        if (relResult.warning() != null) {
            errors.add(relResult.warning());
            return;
        }
        seenInBatch.add(name.toLowerCase(Locale.ROOT));
        valid.add(new Friend(name, dateResult.year(), dateResult.month(), dateResult.day(), relResult.relationship()));
    }

    private static boolean looksLikeHeader(String line) {
        return line != null && line.matches(
                "(?i)^\\s*\"?name\"?\\s*,\\s*\"?(birthday|date)\"?\\s*(,\\s*\"?relationship\"?\\s*)?$");
    }

    private static String validateName(String name, int lineNum, Set<String> existingNames,
                                       Set<String> seenInBatch, Lang lang) {
        if (name.isBlank()) {
            return Messages.get(lang, Messages.BULK_ERROR_NAME_EMPTY, lineNum);
        }
        if (name.length() > 100) {
            return Messages.get(lang, Messages.BULK_ERROR_NAME_LONG, lineNum);
        }
        String lower = name.toLowerCase(Locale.ROOT);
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
            if (dateStr.endsWith(".") || dateStr.matches("\\d{2}\\.\\d{2}$")) {
                String normalized = dateStr.endsWith(".") ? dateStr.substring(0, dateStr.length() - 1) : dateStr;
                String[] parts = normalized.split("\\.");
                if (parts.length == 2) {
                    int day = Integer.parseInt(parts[0]);
                    int month = Integer.parseInt(parts[1]);
                    java.time.MonthDay birthday = java.time.MonthDay.of(month, day);
                    return new DateParseResult(null, birthday.getMonthValue(), birthday.getDayOfMonth());
                }
            }

            LocalDate date = LocalDate.parse(dateStr, FMT);
            if (date.isAfter(today)) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_DATE_FUTURE, lineNum, display(name)));
                return null;
            }
            return new DateParseResult(date.getYear(), date.getMonthValue(), date.getDayOfMonth());
        } catch (Exception e) {
            log.debug("bulk.parse.date.invalid: line={}, value={}", lineNum, dateStr, e);
            errors.add(Messages.get(lang, Messages.BULK_ERROR_DATE_INVALID, lineNum,
                    display(name), display(dateStr)));
            return null;
        }
    }

    private record RelationshipParseResult(Relationship relationship, String warning) {}

    private static RelationshipParseResult parseRelationship(String relStr, String name, int lineNum, Lang lang) {
        if (relStr.isBlank()) {
            return new RelationshipParseResult(null, null);
        }
        try {
            return new RelationshipParseResult(Relationship.valueOf(relStr.toUpperCase(Locale.ROOT)), null);
        } catch (IllegalArgumentException e) {
            log.debug("bulk.parse.unknown.relationship: line={}, value={}", lineNum, relStr, e);
            return new RelationshipParseResult(
                    null,
                    Messages.get(lang, Messages.BULK_ERROR_RELATIONSHIP_INVALID, lineNum,
                            display(name), display(relStr))
            );
        }
    }

    private static String display(String value) {
        String clipped = value.length() <= 100 ? value : value.substring(0, 97) + "…";
        return HtmlEscaper.escape(clipped);
    }
}
