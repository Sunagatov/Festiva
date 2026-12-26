package com.festiva.friend.entity;

import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;

import java.util.List;

import static com.festiva.friend.entity.Relationship.*;

// Explicit bits are stable across deployments for already-sent filter buttons.
public enum RelationshipGroup {
    COUPLE(1, Messages.REL_COUPLE, PARTNER, WIFE, HUSBAND, FIANCE, FIANCEE, BOYFRIEND, GIRLFRIEND, SWEETHEART),
    FAMILY(2, Messages.REL_FAMILY, MUM, DAD, SISTER, BROTHER, DAUGHTER, SON, GUARDIAN, WARD,
            FOSTER_MUM, FOSTER_DAD, FOSTER_DAUGHTER, FOSTER_SON,
            MATERNAL_HALF_SISTER, MATERNAL_HALF_BROTHER, PATERNAL_HALF_SISTER, PATERNAL_HALF_BROTHER),
    RELATIVES(4, Messages.REL_RELATIVES,
            GRANDMOTHER, GRANDFATHER, AUNT, UNCLE, NEPHEW, NIECE, GRANDSON, GRANDDAUGHTER,
            GREAT_GRANDMOTHER, GREAT_GRANDFATHER, GREAT_GRANDCHILD, COUSIN, GODMOTHER, GODFATHER, GODSON, GODDAUGHTER,
            MOTHER_IN_LAW, FATHER_IN_LAW, DAUGHTER_IN_LAW, SON_IN_LAW, STEPMUM, STEPDAD, STEPDAUGHTER, STEPSON,
            HUSBANDS_MOTHER, HUSBANDS_FATHER, HUSBANDS_SISTER, HUSBANDS_BROTHER,
            WIFES_SISTER, WIFES_BROTHER, BROTHERS_WIFE, SISTERS_HUSBAND,
            FEMALE_COUSIN, MALE_COUSIN, FEMALE_SECOND_COUSIN, MALE_SECOND_COUSIN,
            GREAT_AUNT, GREAT_UNCLE, STEPSISTER, STEPBROTHER,
            GREAT_NIECE, GREAT_NEPHEW, COUSINS_DAUGHTER, COUSINS_SON,
            PARENTS_FEMALE_COUSIN, PARENTS_MALE_COUSIN, CHILDS_MOTHER_IN_LAW, CHILDS_FATHER_IN_LAW),
    FRIENDS(8, Messages.REL_FRIENDS,
            FRIEND, BRO, BEST_FRIEND, BESTIE, CLOSE_FRIEND, CHILDHOOD_FRIEND, ONLINE_FRIEND, SCHOOL_FRIEND,
            WIFES_FEMALE_FRIEND, WIFES_MALE_FRIEND, HUSBANDS_MALE_FRIEND, HUSBANDS_FEMALE_FRIEND,
            PARTNERS_COLLEAGUE, CHILDS_FRIEND, CHILDS_FRIENDS_PARENT, FAMILY_FRIEND,
            ACQUAINTANCE, GOOD_ACQUAINTANCE, FRIEND_OF_FRIEND, ONLINE_ACQUAINTANCE,
            FAMILY_ACQUAINTANCE, OLD_ACQUAINTANCE, TRAVEL_ACQUAINTANCE, CASUAL_FRIEND,
            NEIGHBOUR, ROOMMATE, FORMER_NEIGHBOUR, CHILDHOOD_NEIGHBOUR, LANDLORD, TENANT, FELLOW_DOG_OWNER, GYM_BUDDY,
            SOULMATE, CLOSE_PERSON, SPECIAL_PERSON, LIKE_FAMILY, PEN_PAL, TRAVEL_BUDDY, DRINKING_BUDDY, GAMING_FRIEND),
    WORK(16, Messages.REL_WORK, COLLEAGUE, MANAGER, EMPLOYEE, CLIENT, BUSINESS_PARTNER, FORMER_COLLEAGUE, COFOUNDER),
    STUDY(32, Messages.REL_STUDY, CLASSMATE, UNIVERSITY_FRIEND, TEACHER, STUDENT, MENTOR, COACH, TEAMMATE, TUTOR),
    PETS(64, Messages.REL_PETS, PET),
    OTHERS(128, Messages.REL_OTHERS, OTHER),
    NONE(256, Messages.REL_NONE);

    public final int bit;
    public final List<Relationship> choices;
    private final String key;

    RelationshipGroup(int bit, String key, Relationship... choices) {
        this.bit = bit;
        this.key = key;
        this.choices = List.of(choices);
    }

    public String label(Lang lang) {
        return Messages.get(lang, key);
    }

    public String shortLabel(Lang lang) {
        String text = label(lang);
        return this == NONE ? text : text.substring(text.indexOf(' ') + 1);
    }

    public static RelationshipGroup of(Relationship value) {
        if (value == null) return NONE;
        for (var group : values()) {
            if (group.choices.contains(value)) return group;
        }
        throw new IllegalStateException("Unmapped relationship");
    }
}
