package com.festiva.holiday;

import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.util.*;

public record HolidaySettings(Set<String> enabled, Map<String, Personal> personal,
                              Map<String, Set<String>> contacts, Set<Integer> leads, long revision,
                              Boolean paused, Integer hour, String setupId) {
    static final List<Integer> INTERVALS = List.of(0, 1, 3, 7, 14);

    public HolidaySettings {
        if (leads == null) leads = new TreeSet<>();
    }

    public boolean isPaused() { return Boolean.TRUE.equals(paused); }

    public int effectiveHour(int fallback) { return hour == null ? fallback : hour; }

    /** Use only intervals supported by both the picker and the reminder translations. */
    public List<Integer> selectedLeads() {
        return INTERVALS.stream().filter(leads::contains).toList();
    }

    HolidaySettings withTiming(boolean mute, Integer atHour) {
        return new HolidaySettings(enabled, personal, contacts, leads, revision, mute, atHour, null);
    }

    public HolidaySettings nextRevision() {
        // Changing any holiday preference invalidates outstanding quick setup buttons.
        return new HolidaySettings(enabled, personal, contacts, leads, revision + 1, paused, hour, null);
    }

    public HolidaySettings() {
        this(new LinkedHashSet<>(), new LinkedHashMap<>(), new HashMap<>(), new TreeSet<>(Set.of(1)), 0, false, null, null);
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
            if (type == null || !HolidayCalendar.TYPES.contains(type) || name == null
                    || (type.equals("custom") && name.isBlank())) throw new IllegalArgumentException();
            MonthDay anniversary = MonthDay.of(month, day);
            if (year != null && (year < 1 || !anniversary.isValidYear(year))) throw new IllegalArgumentException();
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

    public record EventList(List<Event> events, int invalidCount) {}

    public EventList upcoming(LocalDate from, Lang lang) {
        return resolveEvents(enabled, from, lang);
    }

    EventList resolveEvents(Collection<String> ids, LocalDate from, Lang lang) {
        var events = new ArrayList<Event>();
        int invalid = 0;
        for (String id : ids) {
            try {
                events.add(HolidayCalendar.resolve(id, this, from, lang));
            } catch (IllegalArgumentException | DateTimeException badRecord) {
                invalid++;
            }
        }
        events.sort(Comparator.comparing(Event::date).thenComparing(Event::id));
        return new EventList(List.copyOf(events), invalid);
    }
}
