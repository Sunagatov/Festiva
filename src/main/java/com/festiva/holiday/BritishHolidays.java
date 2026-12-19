package com.festiva.holiday;

import java.time.LocalDate;
import java.time.MonthDay;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;

import static java.time.DayOfWeek.*;

/** Regional membership is independent of event identity and reminder delivery. */
final class BritishHolidays {
    private BritishHolidays() {}

    static final List<String> GROUPS = List.of("uk", "bank", "england", "scotland", "wales", "ni");
    private static final Set<String> CELEBRATIONS = Set.of("newyear", "valentine", "eve", "goodfriday",
            "westereaster", "decchristmas", "ukmother", "ukfather", "bonfire", "remembrance", "boxing",
            "halloween", "armistice", "christmaseve", "kingsbirthday", "armedforces", "commonwealth",
            "aprilfools", "pancake");
    private static final Set<String> COMMON = Set.of("newyear", "goodfriday", "mayday", "springbank",
            "decchristmas", "boxing", "xmassub", "boxingsub", "newyearsat");
    private static final Set<String> OUTSIDE_SCOTLAND = Set.of("eastermonday", "summerbank", "newyearsun");
    private static final Set<String> SCOTLAND = Set.of("secondjan", "secondsub", "scotnewyear",
            "scotsummer", "andrew", "andrewsub");
    private static final Set<String> NORTHERN_IRELAND = Set.of("patrick", "patricksub", "boyne", "boynesub");

    static boolean includes(String id) {
        return GROUPS.stream().anyMatch(group -> contains(group, id));
    }

    static boolean contains(String group, String id) {
        if (group.equals("uk")) return CELEBRATIONS.contains(id);
        if (COMMON.contains(id)) return GROUPS.contains(group);
        return switch (group) {
            case "bank" -> OUTSIDE_SCOTLAND.contains(id) || SCOTLAND.contains(id) || NORTHERN_IRELAND.contains(id);
            case "england" -> OUTSIDE_SCOTLAND.contains(id) || id.equals("george");
            case "wales" -> OUTSIDE_SCOTLAND.contains(id) || id.equals("david");
            case "scotland" -> SCOTLAND.contains(id) || id.equals("burns") || id.equals("hogmanay");
            case "ni" -> OUTSIDE_SCOTLAND.contains(id) || NORTHERN_IRELAND.contains(id);
            default -> false;
        };
    }

    // Keep the celebration on its actual date. A separate opt-in occurrence covers the day off.
    static HolidayCalendar.Rule substitute(String id, int month, int day) {
        MonthDay holiday = MonthDay.of(month, day);
        return new HolidayCalendar.Rule(id, "bank", from -> {
            for (int year = from.getYear(); ; year++) {
                var date = holiday.atYear(year);
                var weekday = date.getDayOfWeek();
                if (weekday != SATURDAY && weekday != SUNDAY) continue;
                // 1 January on Saturday moves to Monday across the UK. On Sunday, Scotland
                // already observes 2 January on Monday, so its substitute is Tuesday.
                LocalDate observed = switch (id) {
                    case "newyearsat" -> weekday == SATURDAY ? date.plusDays(2) : null;
                    case "newyearsun" -> weekday == SUNDAY ? date.plusDays(1) : null;
                    case "scotnewyear" -> weekday == SUNDAY ? date.plusDays(2) : null;
                    // Consecutive holidays reserve both dates before allocating replacements.
                    case "xmassub", "boxingsub", "secondsub" -> date.plusDays(2);
                    default -> date.with(TemporalAdjusters.next(MONDAY));
                };
                if (observed != null && !observed.isBefore(from)) return observed;
            }
        });
    }
}
