package com.festiva.friend.validation;

import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("BulkAddParser")
@SuppressWarnings("unused")
class BulkAddParserTest extends MessagesTestSupport {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"29.02.2023", "30.02.2024", "31.04.2000", "29.02.1900", "28.02.0000"})
    void impossibleFullDatesAreRejectedInsteadOfNormalized(String date) {
        for (Lang lang : Lang.values()) {
            var result = BulkAddParser.parse(List.of("Alice," + date), Set.of(), lang,
                    LocalDate.of(2026, 12, 10));
            assertThat(result.valid()).isEmpty();
            assertThat(result.errors()).hasSize(1);
        }
    }

    @Test
    void validLeapDaysKeepKnownAndUnknownYears() {
        var result = parse(List.of("Alice,29.02.2000", "Bob,29.02."), Set.of());
        assertThat(result.errors()).isEmpty();
        assertThat(result.valid()).hasSize(2);
        assertThat(result.valid().get(0).getBirthDate()).isEqualTo(LocalDate.of(2000, 2, 29));
        assertThat(result.valid().get(1).hasYear()).isFalse();
        assertThat(result.valid().get(1).getBirthMonthDay()).isEqualTo(java.time.MonthDay.of(2, 29));
    }


    private static final LocalDate TODAY = LocalDate.of(2024, 3, 15);

    private static BulkAddParser.ParseResult parse(List<String> lines, Set<String> existing) {
        return BulkAddParser.parse(lines, existing, Lang.EN, TODAY);
    }

    @Test
    @DisplayName("valid rows without header → all parsed correctly")
    void validRows_noParsedCorrectly() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,15.03.1990", "Bob,22.07.1985"), Set.of());

        assertThat(r.valid()).hasSize(2);
        assertThat(r.errors()).isEmpty();
        assertThat(r.valid().getFirst().getName()).isEqualTo("Alice");
        assertThat(r.valid().getFirst().getBirthDate()).isEqualTo(LocalDate.of(1990, 3, 15));
        assertThat(r.valid().get(1).getName()).isEqualTo("Bob");
    }

    @Test
    @DisplayName("first row contains 'name' → header is skipped")
    void headerRow_isSkipped() {
        BulkAddParser.ParseResult r = parse(List.of("name,birthday", "Alice,15.03.1990"), Set.of());

        assertThat(r.valid()).hasSize(1);
        assertThat(r.valid().getFirst().getName()).isEqualTo("Alice");
    }

    @Test
    @DisplayName("header detection is case-insensitive")
    void headerRow_caseInsensitive() {
        BulkAddParser.ParseResult r = parse(List.of("Name,Birthday", "Bob,22.07.1985"), Set.of());

        assertThat(r.valid()).hasSize(1);
    }

    @Test
    @DisplayName("friend named Birthday is not mistaken for a header")
    void birthdayName_isNotHeader() {
        BulkAddParser.ParseResult r = parse(List.of("Birthday,15.03.1990"), Set.of());

        assertThat(r.valid()).singleElement().extracting("name").isEqualTo("Birthday");
        assertThat(r.errors()).isEmpty();
    }

    @Test
    @DisplayName("blank lines are ignored")
    void blankLines_areIgnored() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,15.03.1990", "  ", "", "Bob,22.07.1985"), Set.of());

        assertThat(r.valid()).hasSize(2);
        assertThat(r.errors()).isEmpty();
    }

    @Test
    @DisplayName("name already in existing set → rejected with error")
    void existingName_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,15.03.1990"), Set.of("alice"));

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("duplicate name within batch → second occurrence rejected")
    void duplicateInBatch_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,15.03.1990", "Alice,01.01.2000"), Set.of());

        assertThat(r.valid()).hasSize(1);
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("date not in DD.MM.YYYY format → rejected with error")
    void invalidDateFormat_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,1990-03-15"), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("birth date in the future → rejected")
    void futureDate_isRejected() {
        String future = TODAY.plusDays(1)
                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT));
        BulkAddParser.ParseResult r = parse(List.of("Alice," + future), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("row without comma → rejected with error")
    void missingComma_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of("Alice 15.03.1990"), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("empty name before comma → rejected with error")
    void emptyName_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of(",15.03.1990"), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("name longer than 100 characters → rejected with error")
    void nameTooLong_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of("A".repeat(101) + ",15.03.1990"), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("more than MAX_ENTRIES rows → only first MAX_ENTRIES processed, error added")
    void exceedsMaxEntries_capsAndAddsError() {
        List<String> lines = new ArrayList<>();
        for (int i = 1; i <= BulkAddParser.MAX_ENTRIES + 5; i++) {
            lines.add("Person" + i + ",01.01.1990");
        }
        BulkAddParser.ParseResult r = parse(lines, Set.of());

        assertThat(r.valid()).hasSize(BulkAddParser.MAX_ENTRIES);
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("empty input list → returns single error and noData=true")
    void emptyInput_returnsError() {
        BulkAddParser.ParseResult r = parse(List.of(), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
        assertThat(r.noData()).isTrue();
    }

    @Test
    @DisplayName("only blank lines → returns single error and noData=true")
    void onlyBlankLines_returnsError() {
        BulkAddParser.ParseResult r = parse(List.of("  ", "\t", ""), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
        assertThat(r.noData()).isTrue();
    }

    @Test
    @DisplayName("header-only CSV → noData=true")
    void headerOnly_returnsNoData() {
        BulkAddParser.ParseResult r = parse(List.of("name,birthday,relationship"), Set.of());

        assertThat(r.noData()).isTrue();
        assertThat(r.valid()).isEmpty();
    }

    @Test
    @DisplayName("valid row RU → error messages in Russian")
    void invalidRow_ru_returnsRuError() {
        BulkAddParser.ParseResult r = BulkAddParser.parse(List.of(",15.03.1990"), Set.of(), Lang.RU, TODAY);

        assertThat(r.errors()).hasSize(1);
        assertThat(r.errors().getFirst())
                .contains(com.festiva.i18n.Messages.get(Lang.RU, com.festiva.i18n.Messages.BULK_ERROR_NAME_EMPTY, 1));
    }

    @Test
    @DisplayName("relationship column present → parsed and set on friend")
    void relationshipColumn_parsedCorrectly() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,15.03.1990,friend"), Set.of());

        assertThat(r.valid()).hasSize(1);
        assertThat(r.valid().getFirst().getRelationship()).isEqualTo(Relationship.FRIEND);
    }

    @Test
    @DisplayName("unknown relationship value → row is rejected")
    void unknownRelationship_isRejected() {
        BulkAddParser.ParseResult r = parse(List.of("Alice,15.03.1990,alien"), Set.of());

        assertThat(r.valid()).isEmpty();
        assertThat(r.errors()).hasSize(1);
    }

    @Test
    @DisplayName("mix of valid and invalid rows → valid saved, errors collected")
    void mixedRows_validSavedErrorsCollected() {
        BulkAddParser.ParseResult r = parse(List.of(
                "Alice,15.03.1990",
                "bad-line",
                "Bob,22.07.1985",
                ",01.01.2000"
        ), Set.of());

        assertThat(r.valid()).hasSize(2);
        assertThat(r.errors()).hasSize(2);
    }

    @Test
    void malformedCsvIsRejectedWithoutSavingAnEarlierRow() {
        var result = parse(List.of("First,01.01.", "\"Missing end,01.02."), Set.of());
        assertThat(result.valid()).isEmpty();
        assertThat(result.errors()).hasSize(1);
    }

    @Test
    void unexpectedColumnsAndEmbeddedNullsDoNotCreateMisleadingContacts() {
        var result = parse(List.of("First,01.01.,friend,extra", "Second\0name,02.02."), Set.of());
        assertThat(result.valid()).isEmpty();
        assertThat(result.errors()).hasSize(2);
    }

    @Test
    void yearlessDatesDoNotAcceptSignsOrRepeatedDots() {
        var result = parse(List.of("First,01.02...", "Second,+1.01.", "Third,1.2."), Set.of());
        assertThat(result.valid()).extracting(f -> f.getName()).containsExactly("Third");
        assertThat(result.errors()).hasSize(2);
    }

    @Test
    void emptyLinesInsideQuotedNamesAreDataAndOutsideAreIgnored() {
        var result = parse(List.of("  ", "name,date", "  ", "\"Alex", "", "  ", "Jr.\",29.02.2000", ""), Set.of());
        assertThat(result.errors()).isEmpty();
        assertThat(result.valid()).singleElement().satisfies(friend ->
                assertThat(friend.getName()).isEqualTo("Alex\n\n  \nJr."));
    }
}
