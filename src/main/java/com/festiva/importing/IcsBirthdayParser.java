package com.festiva.importing;

import com.festiva.friend.api.FriendService;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Reads birthday VEVENTs, keeping calendar dates in their original local time. */
public final class IcsBirthdayParser {
    private static final DateTimeFormatter DATE = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("yyyyMMdd['T'HHmmss['Z']]")
            .parseDefaulting(ChronoField.ERA, 1).toFormatter(Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern BIRTHDAY = Pattern.compile(
            "(?iuU)\\b(birthday|bday|born|день рождения|др)\\b");

    private IcsBirthdayParser() {}

    public record IcsEntry(String summary, LocalDate date, boolean yearTrusted) {
        @Override public String toString() { return "IcsEntry[redacted]"; }
    }

    public static List<IcsEntry> parse(List<String> lines, LocalDate today) {
        List<IcsEntry> result = new ArrayList<>();
        Event event = null;
        int count = 0;
        int depth = 0;
        boolean cancelledCalendar = false;
        for (String line : unfold(lines)) {
            if (line.equalsIgnoreCase("BEGIN:VCALENDAR") || line.equalsIgnoreCase("END:VCALENDAR")) {
                cancelledCalendar = false;
                event = null;
            } else if (event == null && line.equalsIgnoreCase("METHOD:CANCEL")) {
                cancelledCalendar = true;
            } else if (line.equalsIgnoreCase("BEGIN:VEVENT")) {
                if (++count > 1000) throw new IllegalArgumentException("Too many calendar events");
                event = cancelledCalendar ? null : new Event();
                depth = 0;
            } else if (event != null) {
                if (line.equalsIgnoreCase("END:VEVENT")) {
                    IcsEntry entry = depth == 0 ? event.birthday(today) : null;
                    if (entry != null) {
                        if (result.size() >= FriendService.FRIEND_CAP) throw new IllegalArgumentException("Too many birthdays");
                        result.add(entry);
                    }
                    event = null;
                } else if (line.regionMatches(true, 0, "BEGIN:", 0, 6)) {
                    depth++;
                } else if (line.regionMatches(true, 0, "END:", 0, 4)) {
                    depth--;
                } else if (depth == 0) {
                    event.read(line);
                }
            }
        }
        return result;
    }

    private static final class Event {
        private String summary;
        private String start;
        private String birthDate;
        private boolean yearly;
        private boolean googleBirthday;
        private boolean birthdayCategory;
        private boolean cancelled;

        void read(String line) {
            int colon = valueSeparator(line);
            if (colon < 1) return;
            int parameter = line.indexOf(';');
            String key = line.substring(0, parameter >= 0 && parameter < colon ? parameter : colon);
            String value = line.substring(colon + 1).trim();
            switch (key.toUpperCase(Locale.ROOT)) {
                case "SUMMARY" -> summary = unescapeIcsText(value).trim();
                case "DTSTART" -> start = value;
                case "BDAY" -> birthDate = value;
                case "STATUS" -> cancelled |= value.equalsIgnoreCase("CANCELLED");
                case "X-GOOGLE-CALENDAR-CONTENT-TYPE" -> googleBirthday = value.equalsIgnoreCase("birthday");
                case "CATEGORIES" -> birthdayCategory |= hasBirthdayCategory(value);
                case "RRULE" -> {
                    for (String part : value.split(";")) yearly |= part.equalsIgnoreCase("FREQ=YEARLY");
                }
            }
        }

        IcsEntry birthday(LocalDate today) {
            if (cancelled || summary == null || summary.isBlank()) return null;
            boolean explicit = birthDate != null || googleBirthday;
            if (!explicit && !birthdayCategory && !(yearly && BIRTHDAY.matcher(summary).find())) return null;
            // DTSTART may be a recurrence anchor. Never replace a supplied BDAY with it.
            String raw = birthDate != null ? birthDate : start;
            if (raw == null) return null;
            try {
                LocalDate date = LocalDate.parse(raw, DATE);
                boolean trusted = explicit && date.getYear() > 1900 && date.getYear() < today.getYear();
                return new IcsEntry(summary, date, trusted);
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
    }

    // RFC 5545 allows colons in quoted parameters such as ALTREP="cid:...".
    private static int valueSeparator(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') quoted = !quoted;
            if (ch == ':' && !quoted) return i;
        }
        return -1;
    }

    private static boolean hasBirthdayCategory(String value) {
        int start = 0;
        for (int i = 0; i <= value.length(); i++) {
            if (i == value.length() || value.charAt(i) == ',') {
                String category = value.substring(start, i).trim();
                if (category.equalsIgnoreCase("birthday") || category.equalsIgnoreCase("birthdays")) return true;
                start = i + 1;
            } else if (value.charAt(i) == '\\') {
                i++; // An escaped comma belongs to this category.
            }
        }
        return false;
    }

    private static List<String> unfold(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            if (!line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t')) {
                if (!out.isEmpty()) {
                    if (out.getLast().length() + line.length() - 1 > ImportFileReader.MAX_LINE_CHARS) {
                        throw new IllegalArgumentException("Calendar logical line is too long");
                    }
                    out.set(out.size() - 1, out.getLast() + line.substring(1));
                }
            } else {
                out.add(line.replace("\r", ""));
            }
        }
        return out;
    }

    private static String unescapeIcsText(String value) {
        StringBuilder decoded = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()) {
                char escaped = value.charAt(++i);
                switch (escaped) {
                    case 'n', 'N' -> decoded.append(' ');
                    case '\\', ',', ';' -> decoded.append(escaped);
                    default -> decoded.append('\\').append(escaped);
                }
            } else {
                decoded.append(ch);
            }
        }
        return decoded.toString();
    }
}
