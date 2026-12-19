package com.festiva.holiday;

import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class HolidayCalendarTest extends MessagesTestSupport {
    @ParameterizedTest
    @CsvSource({
            "newyear,2026-12-31,2027-01-01", "women,2027-03-08,2027-03-08",
            "father,2026-01-01,2026-10-18", "mother,2026-01-01,2026-11-29",
            "admin,2026-01-01,2026-07-31", "builder,2026-01-01,2026-08-09",
            "westereaster,2026-01-01,2026-04-05", "westereaster,2026-12-19,2027-03-28",
            "ukmother,2026-12-19,2027-03-07", "ukfather,2026-12-19,2027-06-20",
            "goodfriday,2026-12-19,2027-03-26", "mayday,2026-12-19,2027-05-03",
            "springbank,2026-12-19,2027-05-31", "remembrance,2026-12-19,2027-11-14",
            "boxing,2026-12-19,2026-12-26", "christmas,2026-12-19,2027-01-07",
            "medic,2026-01-01,2026-06-21", "programmer,2024-01-01,2024-09-12",
            "programmer,2026-01-01,2026-09-13", "christmas,2026-12-31,2027-01-07",
            "easter,2024-01-01,2024-05-05", "easter,2026-12-31,2027-05-02",
            "maslenitsa,2026-01-01,2026-02-16", "forgiveness,2026-01-01,2026-02-22",
            "palm,2026-01-01,2026-04-05", "trinity,2026-01-01,2026-05-31",
            "ramadan,2024-01-01,2024-03-11", "fitr,2024-01-01,2024-04-10",
            "adha,2024-01-01,2024-06-16", "hijri,2024-01-01,2024-07-07"
    })
    void dates(String id, LocalDate from, LocalDate expected) {
        assertThat(HolidayCalendar.resolve(id, new HolidaySettings(), from, Lang.RU).date()).isEqualTo(expected);
    }

    @Test void allRulesAreUniqueLocalizedAndOptIn() {
        var settings = new HolidaySettings();
        var today = LocalDate.of(2026, 12, 31);
        assertThat(settings.upcoming(today, Lang.EN).events()).isEmpty();
        for (var rule : HolidayCalendar.RULES) assertThat(settings.enabled().add(rule.id())).isTrue();
        assertThat(settings.enabled()).hasSize(87);
        for (Lang lang : Lang.values()) {
            var selection = settings.upcoming(today, lang);
            assertThat(selection.invalidCount()).isZero();
            var events = selection.events();
            assertThat(events).hasSize(settings.enabled().size());
            assertThat(events).extracting(HolidaySettings.Event::date).isSorted();
            for (var event : events) {
                assertThat(event.title()).doesNotContain("holiday_");
                assertThat(event.date()).isBetween(today, today.plusYears(event.group().equals("bank") ? 12 : 1));
            }
            for (String type : HolidayCalendar.TYPES) {
                var personal = HolidaySettings.Personal.parse(type, "08.03 Test");
                assertThat(personal.next("saved", today, lang).title()).contains("Test").doesNotContain("holiday_");
            }
        }
    }

    @Test void leapDateAndStartYearAreRespected() {
        var event = HolidaySettings.Personal.parse("wedding", "29.02.2024 A & B");
        assertThat(event.next("saved", LocalDate.of(2022, 2, 1), Lang.EN).date()).isEqualTo("2024-02-29");
        var next = event.next("saved", LocalDate.of(2025, 2, 1), Lang.RU);
        assertThat(next.date()).isEqualTo("2025-02-28");
        assertThat(next.title()).contains("1 год");
        assertThat(event.next("saved", LocalDate.of(2028, 2, 1), Lang.EN).date()).isEqualTo("2028-02-29");
        for (String value : Set.of("31.02", "29.02.2023", "0.2", "12.12.0000", "13.03 Name\nmore", "01.01 " + "z".repeat(61)))
            assertThatThrownBy(() -> HolidaySettings.Personal.parse("wedding", value)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> HolidaySettings.Personal.parse("custom", "12.02")).isInstanceOf(IllegalArgumentException.class);
    }
}
