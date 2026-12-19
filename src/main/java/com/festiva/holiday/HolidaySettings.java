package com.festiva.holiday;

import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;

import java.time.LocalDate;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.util.*;

public record HolidaySettings(Set<String> enabled, Map<String, Personal> personal,
                              Map<String, Set<String>> contacts, Set<Integer> leads, long revision) {
    public HolidaySettings() {
        this(new LinkedHashSet<>(), new LinkedHashMap<>(), new HashMap<>(), new TreeSet<>(Set.of(1)), 0);
    }

    public record Event(String id, String group, String title, LocalDate date) {
        String dateLabel(Lang lang) {
            return date.format(DateTimeFormatter.ofPattern("d MMM yyyy", lang.locale()));
        }
    }

    public record Personal(String type, String name, int month, int day, Integer year) {
        static Personal parse(String type, String input) {
            if (!HolidayCalendar.TYPES.contains(type)) throw new IllegalArgumentException();
            var match = java.util.regex.Pattern.compile("(\\d{1,2})[.](\\d{1,2})(?:[.](\\d{4}))?(?: +(.{1,60}))?")
                    .matcher(input.strip());
            if (!match.matches()) throw new IllegalArgumentException();
            int day = Integer.parseInt(match.group(1)), month = Integer.parseInt(match.group(2));
            Integer year = match.group(3) == null ? null : Integer.valueOf(match.group(3));
            MonthDay date = MonthDay.of(month, day);
            if (year != null && (year < 1 || !date.isValidYear(year))) throw new IllegalArgumentException();
            String name = match.group(4) == null ? "" : match.group(4).strip();
            if (name.isBlank() && type.equals("custom")) throw new IllegalArgumentException();
            if (name.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
            return new Personal(type, name, month, day, year);
        }

        Event next(String id, LocalDate from, Lang lang) {
            MonthDay anniversary = MonthDay.of(month, day);
            LocalDate date = anniversary.atYear(year == null ? from.getYear() : Math.max(from.getYear(), year));
            if (date.isBefore(from)) date = anniversary.atYear(from.getYear() + 1);
            String title = type.equals("custom") ? "✨ " + name : Messages.get(lang, "holiday_" + type)
                    + (name.isEmpty() ? "" : " · " + name);
            if (year != null && date.getYear() > year) {
                int years = date.getYear() - year;
                title += " · " + (lang == Lang.RU ? Messages.yearsRu(lang, years)
                        : years + (years == 1 ? " year" : " years"));
            }
            return new Event(id, "personal", title, date);
        }
    }

    public List<Event> upcoming(LocalDate from, Lang lang) {
        return enabled.stream().map(id -> HolidayCalendar.resolve(id, this, from, lang))
                .sorted(Comparator.comparing(Event::date).thenComparing(Event::id)).toList();
    }
}
