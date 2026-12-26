package com.festiva.friend.handler;

import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class QuickBirthdayTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

    @Test
    void everyDisplayedRelationshipCanBeTypedInEitherLanguage() {
        for (var relationship : Relationship.values()) {
            for (var lang : Lang.values()) {
                String label = relationship.label(lang).split(" ", 2)[1];
                var draft = QuickBirthday.parse("Alex 15.03 " + label, TODAY);
                assertThat(draft.getRelationship()).as(label).isEqualTo(relationship);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "wife’s friend, WIFES_FEMALE_FRIEND", "husband’s friend, HUSBANDS_MALE_FRIEND",
            "друг жены, WIFES_MALE_FRIEND", "подруга мужа, HUSBANDS_FEMALE_FRIEND",
            "приятельница, CASUAL_FRIEND", "знакомая, ACQUAINTANCE", "хорошая знакомая, GOOD_ACQUAINTANCE",
            "друг ребенка, CHILDS_FRIEND", "лучшая подруга, BESTIE", "коллега партнера, PARTNERS_COLLEAGUE",
            "свекор, HUSBANDS_FATHER", "мама мужа, HUSBANDS_MOTHER", "мама жены, MOTHER_IN_LAW",
            "брат жены, WIFES_BROTHER", "брат мужа, HUSBANDS_BROTHER", "жена брата, BROTHERS_WIFE",
            "кузен, MALE_COUSIN", "кузина, FEMALE_COUSIN", "cousin, COUSIN",
            "wife’s mother, MOTHER_IN_LAW", "wife’s father, FATHER_IN_LAW",
            "husband’s sister, HUSBANDS_SISTER", "wife’s sister, WIFES_SISTER",
            "брат по матери, MATERNAL_HALF_BROTHER", "брат по отцу, PATERNAL_HALF_BROTHER",
            "сводный брат, STEPBROTHER", "приемная дочь, FOSTER_DAUGHTER", "foster mom, FOSTER_MUM",
            "двоюродная тетя, PARENTS_FEMALE_COUSIN", "cousin’s son, COUSINS_SON",
            "сват, CHILDS_FATHER_IN_LAW", "сватья, CHILDS_MOTHER_IN_LAW",
            "школьная подруга, SCHOOL_FRIEND", "подруга по переписке, PEN_PAL", "cofounder, COFOUNDER"
    })
    void acceptsNaturalWordingWithoutMixingUpRelatives(String text, Relationship expected) {
        assertThat(QuickBirthday.parse("Alex 15.03 " + text, TODAY).getRelationship()).isEqualTo(expected);
    }
}
