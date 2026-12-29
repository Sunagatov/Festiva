package com.festiva.importing;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ICS birthday parsing")
@SuppressWarnings("unused")
class IcsBirthdayParserTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"20230229", "20240230", "20260431", "19000229", "00000228"})
    void impossibleCalendarDatesAreRejectedInsteadOfNormalized(String date) {
        assertThat(parse(List.of(
                "BEGIN:VEVENT", "SUMMARY:Alice birthday", "DTSTART;VALUE=DATE:" + date,
                "RRULE:FREQ=YEARLY", "END:VEVENT"))).isEmpty();
    }

    @Test
    void aRealLeapDayKeepsItsCalendarDate() {
        assertThat(extract("BEGIN:VEVENT", "SUMMARY:Alice birthday", "DTSTART;VALUE=DATE:20000229",
                "RRULE:FREQ=YEARLY", "END:VEVENT")).containsExactly("Alice birthday,29.02.2000");
    }

    @Test
    void excessiveEventsAndFoldedLinesAreRejectedBeforeConversion() {
        var events = new java.util.ArrayList<String>();
        for (int i = 0; i < 1001; i++) events.addAll(List.of("BEGIN:VEVENT", "END:VEVENT"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> parse(events))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> parse(
                List.of("SUMMARY:" + "a".repeat(4000), " " + "b".repeat(200))))
                .isInstanceOf(IllegalArgumentException.class);
    }


    private static List<IcsBirthdayParser.IcsEntry> parse(List<String> lines) {
        return IcsBirthdayParser.parse(lines, LocalDate.of(2026, 1, 1));
    }

    private static List<String> extract(String... lines) {
        var format = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT);
        return parse(List.of(lines)).stream()
                .map(entry -> entry.summary() + "," + entry.date().format(format)).toList();
    }

    @Test
    void usesTheImportersLocalYearAndRecognizesRussianSummaries() {
        var lines = List.of("BEGIN:VEVENT", "SUMMARY:Fixture", "bday:20250101", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:День рождения", "DTSTART:19800101", "rrule:freq=yearly", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Other", "CATEGORIES:Family, Birthdays", "DTSTART:19800101", "END:VEVENT");
        assertThat(parse(lines)).extracting(IcsBirthdayParser.IcsEntry::yearTrusted)
                .containsExactly(true, false, false);
        assertThat(IcsBirthdayParser.parse(lines, LocalDate.of(2025, 12, 31)).getFirst().yearTrusted()).isFalse();
    }

    @Test
    @DisplayName("DTSTART;VALUE=DATE → parsed as DD.MM.YYYY")
    void dtstart_valueDate_parsed() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Alice birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Alice birthday,15.03.1990");
    }

    @Test
    @DisplayName("DTSTART datetime format → date part extracted")
    void dtstart_datetime_parsed() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Bob birthday",
                "DTSTART:19850722T000000Z",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Bob birthday,22.07.1985");
    }

    @Test
    @DisplayName("event without RRULE:FREQ=YEARLY → silently skipped")
    void nonYearlyEvent_skipped() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Team Lunch",
                "DTSTART;VALUE=DATE:20240101",
                "RRULE:FREQ=WEEKLY",
                "END:VEVENT"
        );
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("event without RRULE → silently skipped")
    void noRrule_skipped() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:One-off",
                "DTSTART;VALUE=DATE:20240101",
                "END:VEVENT"
        );
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("event without SUMMARY → silently skipped")
    void noSummary_skipped() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("event without DTSTART → silently skipped")
    void noDtstart_skipped() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Alice birthday",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("mixed birthday and non-birthday yearly events → only birthday-like returned")
    void mixed_onlyBirthdayYearlyReturned() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Alice birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT",
                "BEGIN:VEVENT",
                "SUMMARY:Team Lunch",
                "DTSTART;VALUE=DATE:20240601",
                "END:VEVENT",
                "BEGIN:VEVENT",
                "SUMMARY:Bob birthday",
                "DTSTART;VALUE=DATE:19850722",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Alice birthday,15.03.1990", "Bob birthday,22.07.1985");
    }

    @Test
    @DisplayName("ICS line folding → unfolded before parsing")
    void lineFolding_unfolded() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMM",
                " ARY:Alice birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Alice birthday,15.03.1990");
    }

    @Test
    @DisplayName("RRULE with extra params containing FREQ=YEARLY → accepted")
    void rruleWithExtraParams_accepted() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Alice birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY;BYMONTH=3",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Alice birthday,15.03.1990");
    }

    @Test
    @DisplayName("empty file → empty result")
    void emptyFile_returnsEmpty() {
        assertThat(extract()).isEmpty();
    }

    @Test
    @DisplayName("SUMMARY with leading/trailing whitespace → trimmed")
    void summary_trimmed() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:  Alice birthday  ",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Alice birthday,15.03.1990");
    }

    @Test
    @DisplayName("generic yearly recurring event is not imported as a birthday")
    void genericYearlyRecurringEvent_skipped() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Tax Deadline",
                "DTSTART;VALUE=DATE:20240401",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("SUMMARY with parameters is parsed")
    void summaryWithParameters_parsed() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY;LANGUAGE=en:Alice birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Alice birthday,15.03.1990");
    }

    @Test
    @DisplayName("birthday-like yearly event is still accepted")
    void birthdayLikeYearlyEvent_accepted() {
        List<String> result = extract(
                "BEGIN:VEVENT",
                "SUMMARY:Birthday of Bob",
                "DTSTART;VALUE=DATE:19850722",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"
        );
        assertThat(result).containsExactly("Birthday of Bob,22.07.1985");
    }

    @Test
    @DisplayName("escaped commas and semicolons in SUMMARY are decoded")
    void summaryEscapes_areDecoded() {
        var entries = parse(List.of(
                "begin:vevent",
                "summary:Smith\\, Alice\\; birthday",
                "dtstart;value=date:19900315",
                "rrule:freq=yearly",
                "end:vevent"));

        assertThat(entries).singleElement()
                .extracting(IcsBirthdayParser.IcsEntry::summary)
                .isEqualTo("Smith, Alice; birthday");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"n", "N"})
    void escapedBackslashBeforeLetterIsNotDecodedAgain(String letter) {
        var entries = parse(List.of(
                "BEGIN:VEVENT",
                "SUMMARY:Alice\\\\" + letter + " birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"));

        assertThat(entries).singleElement()
                .extracting(IcsBirthdayParser.IcsEntry::summary)
                .isEqualTo("Alice\\" + letter + " birthday");
    }

    @Test
    void textEscapesAreDecodedOnceAndUnknownEscapesArePreserved() {
        var entries = parse(List.of(
                "BEGIN:VEVENT",
                "SUMMARY:Alice birthday\\nBob\\NCarol\\\\\\, Dave\\; Eve\\x\\",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"));

        assertThat(entries).singleElement()
                .extracting(IcsBirthdayParser.IcsEntry::summary)
                .isEqualTo("Alice birthday Bob Carol\\, Dave; Eve\\x\\");
    }

    @Test
    @DisplayName("generic recurring birthday date does not claim a trusted birth year")
    void genericRecurringBirthday_yearIsNotTrusted() {
        var entries = parse(List.of(
                "BEGIN:VEVENT",
                "SUMMARY:Alice birthday",
                "DTSTART;VALUE=DATE:19900315",
                "RRULE:FREQ=YEARLY",
                "END:VEVENT"));

        assertThat(entries).singleElement()
                .extracting(IcsBirthdayParser.IcsEntry::yearTrusted)
                .isEqualTo(false);
    }

    @Test
    void explicitBirthDateWinsRegardlessOfPropertyOrder() {
        assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture", "BDAY:19800502",
                "DTSTART;VALUE=DATE:20260501", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Other", "DTSTART:20260501", "BDAY:19800502", "END:VEVENT"))
                .containsExactly("Fixture,02.05.1980", "Other,02.05.1980");
        assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture", "BDAY:19800231",
                "DTSTART:20260501", "END:VEVENT")).isEmpty();
    }

    @Test
    void alarmMetadataCannotReplaceTheBirthdayOrCancelItsParent() {
        assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture birthday",
                "DTSTART;TZID=Europe/London:19800502T230000", "RRULE:FREQ=YEARLY",
                "BEGIN:VALARM", "SUMMARY:Alarm", "STATUS:CANCELLED", "END:VALARM", "END:VEVENT"))
                .containsExactly("Fixture birthday,02.05.1980");
    }

    @Test
    void cancelledOrMisidentifiedEventsAreSkipped() {
        for (String marker : List.of("RRULE:X-FREQ=YEARLY", "RRULE:FREQ=YEARLYOTHER",
                "CATEGORIES:NonBirthday", "X-GOOGLE-CALENDAR-CONTENT-TYPE:notbirthday")) {
            assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture birthday", "DTSTART:20000101",
                    marker, "END:VEVENT")).isEmpty();
        }
        assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture", "BDAY:20000101",
                "status:cancelled", "END:VEVENT")).isEmpty();
        assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture", "DTSTARTED:20000101",
                "CATEGORIES:BIRTHDAY", "END:VEVENT")).isEmpty();
    }

    @Test
    void invalidTimeAndTrailingTextDoNotBecomeValidBirthdays() {
        for (String value : List.of("20000101junk", "20000101T246000Z", "20000101T")) {
            assertThat(extract("BEGIN:VEVENT", "SUMMARY:Fixture", "BDAY:" + value, "END:VEVENT")).isEmpty();
        }
    }

    @Test
    void quotedParametersAreNeverPartOfTheNameOrDate() {
        var entries = IcsBirthdayParser.parse(List.of("BEGIN:VEVENT",
                "SUMMARY;ALTREP=\"cid:private", " -note\";LANGUAGE=en:Birthday: Alex\\, Jr.",
                "DTSTART;TZID=\"GMT+01:00\":20000229T150000", "RRULE:FREQ=YEARLY", "END:VEVENT"),
                LocalDate.of(2026, 1, 1));
        assertThat(entries).containsExactly(new IcsBirthdayParser.IcsEntry(
                "Birthday: Alex, Jr.", LocalDate.of(2000, 2, 29), false));
    }

    @Test
    void aCancellationDoesNotImportAnInvitationOrHideTheNextCalendar() {
        var entries = IcsBirthdayParser.parse(List.of("BEGIN:VCALENDAR", "METHOD:CANCEL",
                "BEGIN:VEVENT", "SUMMARY:Cancelled", "BDAY:19990101", "END:VEVENT", "END:VCALENDAR",
                "BEGIN:VCALENDAR", "BEGIN:VEVENT", "SUMMARY:Kept", "BDAY:20000202", "END:VEVENT", "END:VCALENDAR"),
                LocalDate.of(2026, 1, 1));
        assertThat(entries).extracting(IcsBirthdayParser.IcsEntry::summary).containsExactly("Kept");
    }

    @Test
    void escapedCommasArePartOfACategory() {
        var entries = IcsBirthdayParser.parse(List.of(
                "BEGIN:VEVENT", "SUMMARY:Meeting", "DTSTART:20000202", "CATEGORIES:Team\\,Birthday", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Alex", "DTSTART:20000202", "CATEGORIES:Team\\,Other,Birthdays", "END:VEVENT"),
                LocalDate.of(2026, 1, 1));
        assertThat(entries).extracting(IcsBirthdayParser.IcsEntry::summary).containsExactly("Alex");
    }
}
