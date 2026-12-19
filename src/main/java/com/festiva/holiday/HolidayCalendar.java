package com.festiva.holiday;

import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.chrono.HijrahDate;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;

import static java.time.DayOfWeek.*;

final class HolidayCalendar {
    private HolidayCalendar() {}

    record Rule(String id, String group, UnaryOperator<LocalDate> next) {
        boolean belongsTo(String category) {
            if (group.equals(category)) return true;
            return switch (category) {
                case "international" -> List.of("newyear", "valentine", "women", "friendship", "eve").contains(id);
                case "british" -> BritishHolidays.includes(id);
                case "main" -> id.equals("christmas");
                case "work" -> id.equals("teacher");
                default -> BritishHolidays.contains(category, id);
            };
        }
    }

    static final List<String> GROUPS = List.of("international", "main", "british", "family", "work", "orthodox", "islam", "catholic");
    static final List<String> TYPES = List.of("wedding", "relationship", "meeting", "engagement", "nameday",
            "memory", "pet", "job", "home", "graduation", "custom");
    static final List<Rule> RULES = List.of(
            fixed("newyear", "main", 1, 1), fixed("oldyear", "main", 1, 14),
            fixed("valentine", "main", 2, 14), fixed("defender", "main", 2, 23),
            fixed("women", "main", 3, 8), fixed("labour", "main", 5, 1),
            fixed("victory", "main", 5, 9), fixed("russia", "main", 6, 12),
            fixed("love", "main", 7, 8), fixed("knowledge", "main", 9, 1),
            fixed("elderly", "main", 10, 1), fixed("teacher", "main", 10, 5),
            fixed("unity", "main", 11, 4), fixed("eve", "main", 12, 31),
            weekday("mother", "family", 11, -1, SUNDAY), weekday("father", "family", 10, 3, SUNDAY),
            fixed("grandparents", "family", 10, 28), fixed("daughter", "family", 4, 25),
            fixed("son", "family", 11, 22), fixed("siblings", "family", 4, 10),
            fixed("children", "family", 6, 1), fixed("families", "family", 5, 15),
            fixed("friendship", "family", 7, 30), fixed("hugs", "family", 1, 21),
            annual("programmer", "work", y -> LocalDate.ofYearDay(y, 256)),
            weekday("medic", "work", 6, 3, SUNDAY), fixed("student", "work", 1, 25),
            fixed("police", "work", 11, 10), weekday("builder", "work", 8, 2, SUNDAY),
            fixed("lawyer", "work", 12, 3), fixed("space", "work", 4, 12),
            weekday("admin", "work", 7, -1, FRIDAY), fixed("coach", "work", 10, 30),
            fixed("accountant", "work", 11, 21),
            western("pancake", "uk", -47), fixed("aprilfools", "uk", 4, 1),
            fixed("halloween", "uk", 10, 31), fixed("armistice", "uk", 11, 11),
            fixed("christmaseve", "uk", 12, 24), weekday("kingsbirthday", "uk", 6, 2, SATURDAY),
            weekday("armedforces", "uk", 6, -1, SATURDAY), weekday("commonwealth", "uk", 3, 2, MONDAY),
            fixed("george", "england", 4, 23), fixed("andrew", "scotland", 11, 30),
            fixed("david", "wales", 3, 1), fixed("patrick", "ni", 3, 17),
            fixed("burns", "scotland", 1, 25), fixed("hogmanay", "scotland", 12, 31),
            fixed("boyne", "ni", 7, 12), fixed("secondjan", "scotland", 1, 2),
            western("eastermonday", "bank", 1), weekday("summerbank", "bank", 8, -1, MONDAY),
            weekday("scotsummer", "scotland", 8, 1, MONDAY),
            BritishHolidays.substitute("xmassub", 12, 25), BritishHolidays.substitute("boxingsub", 12, 26),
            BritishHolidays.substitute("newyearsat", 1, 1), BritishHolidays.substitute("newyearsun", 1, 1),
            BritishHolidays.substitute("scotnewyear", 1, 1), BritishHolidays.substitute("secondsub", 1, 2),
            BritishHolidays.substitute("andrewsub", 11, 30), BritishHolidays.substitute("patricksub", 3, 17),
            BritishHolidays.substitute("boynesub", 7, 12),
            western("ukmother", "uk", -21), weekday("ukfather", "uk", 6, 3, SUNDAY),
            weekday("mayday", "bank", 5, 1, MONDAY),
            annual("springbank", "bank", y -> y == 2022 ? LocalDate.of(2022, 6, 2)
                    : LocalDate.of(y, 5, 1).with(TemporalAdjusters.lastInMonth(MONDAY))),
            fixed("bonfire", "uk", 11, 5), weekday("remembrance", "uk", 11, 2, SUNDAY),
            fixed("boxing", "uk", 12, 26), fixed("decchristmas", "catholic", 12, 25),
            western("goodfriday", "catholic", -2), western("westereaster", "catholic", 0),
            western("pentecost", "catholic", 49), fixed("allsaints", "catholic", 11, 1),
            fixed("presentation", "orthodox", 2, 15), fixed("annunciation", "orthodox", 4, 7),
            fixed("christmas", "orthodox", 1, 7), fixed("epiphany", "orthodox", 1, 19),
            paschal("maslenitsa", -55), paschal("forgiveness", -49), paschal("palm", -7),
            paschal("easter", 0), paschal("trinity", 49),
            lunar("ramadan", 9, 1), lunar("fitr", 10, 1), lunar("adha", 12, 10), lunar("hijri", 1, 1));

    private static Rule fixed(String id, String group, int month, int day) {
        return annual(id, group, MonthDay.of(month, day)::atYear);
    }

    private static Rule weekday(String id, String group, int month, int ordinal, DayOfWeek day) {
        return annual(id, group, y -> LocalDate.of(y, month, 1)
                .with(TemporalAdjusters.dayOfWeekInMonth(ordinal, day)));
    }

    private static Rule annual(String id, String group, IntFunction<LocalDate> date) {
        return new Rule(id, group, from -> {
            LocalDate candidate = date.apply(from.getYear());
            return candidate.isBefore(from) ? date.apply(from.getYear() + 1) : candidate;
        });
    }

    // Gregorian Easter (Meeus/Jones/Butcher). British Mothering Sunday is three weeks earlier.
    private static Rule western(String id, String group, int offset) {
        return annual(id, group, year -> {
            int century = year / 100;
            int golden = year % 19;
            int correction = (century - (century + 8) / 25 + 1) / 3;
            int moon = (19 * golden + century - century / 4 - correction + 15) % 30;
            int sunday = (32 + 2 * (century % 4) + 2 * (year % 100 / 4) - moon - year % 4) % 7;
            int adjustment = (golden + 11 * moon + 22 * sunday) / 451;
            int date = moon + sunday - 7 * adjustment + 114;
            return LocalDate.of(year, date / 31, date % 31 + 1).plusDays(offset);
        });
    }

    private static Rule paschal(String id, int offset) {
        return annual(id, "orthodox", y -> {
            // Julian computus, converted to the Gregorian date for spring of this year.
            int moon = (19 * (y % 19) + 15) % 30;
            int sunday = (2 * (y % 4) + 4 * (y % 7) - moon + 34) % 7;
            int shift = y / 100 - y / 400 - 2;
            return LocalDate.of(y, 3, 22).plusDays(moon + sunday + shift + offset);
        });
    }

    private static Rule lunar(String id, int month, int day) {
        // Umm al-Qura estimates. Two occurrences can fall in one Gregorian year.
        return new Rule(id, "islam", from -> {
            int year = HijrahDate.from(from).get(ChronoField.YEAR);
            LocalDate candidate = LocalDate.from(HijrahDate.of(year, month, day));
            return candidate.isBefore(from) ? LocalDate.from(HijrahDate.of(year + 1, month, day)) : candidate;
        });
    }

    static HolidaySettings.Event resolve(String id, HolidaySettings settings, LocalDate from, Lang lang) {
        var personal = settings.personal().get(id);
        if (personal != null) return personal.next(id, from, lang);
        var rule = RULES.stream().filter(r -> r.id.equals(id)).findFirst().orElseThrow(IllegalArgumentException::new);
        String label = Messages.get(lang, "holiday_" + id);
        LocalDate date = rule.next.apply(from);
        if (rule.group.equals("islam") || (id.equals("kingsbirthday") && date.getYear() > 2027)) label += " ≈";
        return new HolidaySettings.Event(id, rule.group, label, date);
    }
}
