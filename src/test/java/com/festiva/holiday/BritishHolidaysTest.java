package com.festiva.holiday;

import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.util.List;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

class BritishHolidaysTest extends MessagesTestSupport {
    // Recurring bank holiday dates from https://www.gov.uk/bank-holidays.json (19 December 2026).
    // Excludes the 2022 Jubilee and state funeral, 2023 coronation and Scotland's 2026 World Cup day.
    @ParameterizedTest
    @CsvSource({
            "england, 2021, 01-01 04-02 04-05 05-03 05-31 08-30 12-27 12-28",
            "england, 2022, 01-03 04-15 04-18 05-02 06-02 08-29 12-26 12-27",
            "england, 2023, 01-02 04-07 04-10 05-01 05-29 08-28 12-25 12-26",
            "england, 2024, 01-01 03-29 04-01 05-06 05-27 08-26 12-25 12-26",
            "england, 2025, 01-01 04-18 04-21 05-05 05-26 08-25 12-25 12-26",
            "england, 2026, 01-01 04-03 04-06 05-04 05-25 08-31 12-25 12-28",
            "england, 2027, 01-01 03-26 03-29 05-03 05-31 08-30 12-27 12-28",
            "england, 2028, 01-03 04-14 04-17 05-01 05-29 08-28 12-25 12-26",
            "england, 2029, 01-01 03-30 04-02 05-07 05-28 08-27 12-25 12-26",
            "scotland, 2021, 01-01 01-04 04-02 05-03 05-31 08-02 11-30 12-27 12-28",
            "scotland, 2022, 01-03 01-04 04-15 05-02 06-02 08-01 11-30 12-26 12-27",
            "scotland, 2023, 01-02 01-03 04-07 05-01 05-29 08-07 11-30 12-25 12-26",
            "scotland, 2024, 01-01 01-02 03-29 05-06 05-27 08-05 12-02 12-25 12-26",
            "scotland, 2025, 01-01 01-02 04-18 05-05 05-26 08-04 12-01 12-25 12-26",
            "scotland, 2026, 01-01 01-02 04-03 05-04 05-25 08-03 11-30 12-25 12-28",
            "scotland, 2027, 01-01 01-04 03-26 05-03 05-31 08-02 11-30 12-27 12-28",
            "scotland, 2028, 01-03 01-04 04-14 05-01 05-29 08-07 11-30 12-25 12-26",
            "scotland, 2029, 01-01 01-02 03-30 05-07 05-28 08-06 11-30 12-25 12-26",
            "ni, 2021, 01-01 03-17 04-02 04-05 05-03 05-31 07-12 08-30 12-27 12-28",
            "ni, 2022, 01-03 03-17 04-15 04-18 05-02 06-02 07-12 08-29 12-26 12-27",
            "ni, 2023, 01-02 03-17 04-07 04-10 05-01 05-29 07-12 08-28 12-25 12-26",
            "ni, 2024, 01-01 03-18 03-29 04-01 05-06 05-27 07-12 08-26 12-25 12-26",
            "ni, 2025, 01-01 03-17 04-18 04-21 05-05 05-26 07-14 08-25 12-25 12-26",
            "ni, 2026, 01-01 03-17 04-03 04-06 05-04 05-25 07-13 08-31 12-25 12-28",
            "ni, 2027, 01-01 03-17 03-26 03-29 05-03 05-31 07-12 08-30 12-27 12-28",
            "ni, 2028, 01-03 03-17 04-14 04-17 05-01 05-29 07-12 08-28 12-25 12-26",
            "ni, 2029, 01-01 03-19 03-30 04-02 05-07 05-28 07-12 08-27 12-25 12-26",
    })
    void regionalWeekdaysMatchThePublishedCalendar(String region, int year, String dates) {
        var first = LocalDate.of(year, 1, 1);
        var observed = new TreeSet<String>();
        for (var rule : HolidayCalendar.RULES) {
            if (!rule.belongsTo(region) || !rule.belongsTo("bank")) continue;
            var date = rule.next().apply(first);
            if (date.getYear() != year || date.getDayOfWeek().getValue() > 5) continue;
            assertThat(observed.add(date.toString().substring(5))).as(rule.id()).isTrue();
            if (region.equals("england")) assertThat(rule.belongsTo("wales")).isTrue();
        }
        assertThat(observed).containsExactly(dates.split(" "));
    }

    @ParameterizedTest
    @CsvSource({
            "pancake,2027-02-09", "aprilfools,2027-04-01", "halloween,2027-10-31",
            "armistice,2027-11-11", "remembrance,2027-11-14", "christmaseve,2027-12-24",
            "armedforces,2027-06-26", "kingsbirthday,2027-06-12", "commonwealth,2027-03-08",
            "george,2027-04-23", "david,2027-03-01", "patrick,2027-03-17",
            "andrew,2027-11-30", "burns,2027-01-25", "hogmanay,2027-12-31",
            "boyne,2027-07-12", "xmassub,2027-12-27", "boxingsub,2027-12-28"
    })
    void celebrationsAndSubstitutesHaveIndependentDates(String id, LocalDate date) {
        var event = HolidayCalendar.resolve(id, new HolidaySettings(), LocalDate.of(2027, 1, 1), Lang.EN);
        assertThat(event.date()).isEqualTo(date);
        assertThat(HolidayCalendar.resolve(id, new HolidaySettings(), date, Lang.EN).date()).isEqualTo(date);
        assertThat(HolidayCalendar.resolve(id, new HolidaySettings(), date.plusDays(1), Lang.EN).date()).isAfter(date);
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void browseAndConfigureAllRegionsUsingTelegramSizedCallbacks(Lang lang) {
        var settings = new HolidaySettings();
        var view = new HolidayViews(lang, LocalDate.of(2026, 12, 19), settings);
        var ids = new TreeSet<String>();
        for (String group : BritishHolidays.GROUPS) {
            var rules = HolidayCalendar.RULES.stream().filter(r -> r.belongsTo(group)).toList();
            assertThat(rules).isNotEmpty();
            for (var rule : rules) {
                assertThat(rule.belongsTo("british")).as(rule.id()).isTrue();
                ids.add(rule.id());
            }
            for (int page = 0; page < Math.ceilDiv(rules.size(), 8); page++) {
                for (var screen : List.of(view.group(group, page), view.category(group, page))) {
                    assertThat(screen.text).doesNotContain("holiday_");
                    for (var row : screen.markup.getKeyboard()) for (var button : row) {
                        assertThat(button.getText()).isNotBlank().doesNotContain("holiday_");
                        assertThat(button.getCallbackData().getBytes(java.nio.charset.StandardCharsets.UTF_8))
                                .hasSizeLessThanOrEqualTo(64);
                    }
                }
            }
        }
        assertThat(ids).containsExactlyInAnyOrderElementsOf(HolidayCalendar.RULES.stream()
                .filter(rule -> rule.belongsTo("british")).map(HolidayCalendar.Rule::id).toList());
    }
}
