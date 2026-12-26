package com.festiva.friend.handler;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.regex.Pattern;

final class QuickBirthday {
    private static final Pattern DATE = Pattern.compile(
            "^(.+?)\\s+(\\d{1,2})(?:\\.(\\d{1,2})(?:\\.(\\d{4}))?|\\s+(\\p{L}+)(?:\\s+(\\d{4}))?)(?:\\s+(.+))?$");

    /** A plain name keeps the picker. Never silently save malformed date input as a name. */
    static Friend parse(String input, LocalDate today) {
        var match = DATE.matcher(input);
        if (!match.matches()) {
            if (input.matches(".*\\d[./-]\\d.*") || input.contains("\n")) throw new IllegalArgumentException();
            return null;
        }
        if (match.group(1).matches(".*\\d[./-]\\d.*")) throw new IllegalArgumentException();
        int day = Integer.parseInt(match.group(2));
        boolean numeric = match.group(3) != null;
        int month = numeric ? Integer.parseInt(match.group(3)) : month(match.group(5));
        String value = match.group(numeric ? 4 : 6);
        Integer year = value == null ? null : Integer.valueOf(value);
        var friend = new Friend(match.group(1), year, month, day, relationship(match.group(7)));
        if (year != null && (year < 1 || friend.getBirthDate().isAfter(today))) throw new IllegalArgumentException();
        return friend;
    }

    private static int month(String value) {
        for (Month month : Month.values()) {
            for (Lang lang : Lang.values()) {
                if (month.getDisplayName(TextStyle.FULL, lang.locale()).equalsIgnoreCase(value)
                        || month.getDisplayName(TextStyle.FULL_STANDALONE, lang.locale()).equalsIgnoreCase(value))
                    return month.getValue();
            }
        }
        throw new IllegalArgumentException();
    }

    private static Relationship relationship(String value) {
        if (value == null) return null;
        String key = value.toLowerCase(Locale.ROOT).replace('ё', 'е').replace('’', '\'');
        for (Relationship rel : Relationship.values()) {
            for (Lang lang : Lang.values()) {
                String label = rel.label(lang);
                String plain = label.substring(label.indexOf(' ') + 1).toLowerCase(Locale.ROOT).replace('ё', 'е');
                if (plain.equals(key)) return rel;
                if (rel != Relationship.CHILDHOOD_FRIEND && rel != Relationship.ONLINE_FRIEND
                        && rel != Relationship.ROOMMATE && rel != Relationship.GOOD_ACQUAINTANCE) {
                    for (String part : plain.split(" / ")) if (part.equals(key)) return rel;
                }
            }
        }
        return switch (key) {
            case "подруга" -> Relationship.FRIEND;
            case "друг детства", "подруга детства" -> Relationship.CHILDHOOD_FRIEND;
            case "интернет-друг", "интернет-подруга" -> Relationship.ONLINE_FRIEND;
            case "сосед по квартире", "соседка по квартире" -> Relationship.ROOMMATE;
            case "мама мужа", "мать мужа" -> Relationship.HUSBANDS_MOTHER;
            case "папа мужа", "отец мужа" -> Relationship.HUSBANDS_FATHER;
            case "wife's mother", "мама жены", "мать жены" -> Relationship.MOTHER_IN_LAW;
            case "wife's father", "папа жены", "отец жены" -> Relationship.FATHER_IN_LAW;
            case "сестра мужа" -> Relationship.HUSBANDS_SISTER;
            case "брат мужа" -> Relationship.HUSBANDS_BROTHER;
            case "сестра жены" -> Relationship.WIFES_SISTER;
            case "брат жены" -> Relationship.WIFES_BROTHER;
            case "кузина" -> Relationship.FEMALE_COUSIN;
            case "кузен" -> Relationship.MALE_COUSIN;
            case "сестра по матери", "единоутробная сестра" -> Relationship.MATERNAL_HALF_SISTER;
            case "брат по матери", "единоутробный брат" -> Relationship.MATERNAL_HALF_BROTHER;
            case "сестра по отцу", "единокровная сестра" -> Relationship.PATERNAL_HALF_SISTER;
            case "брат по отцу", "единокровный брат" -> Relationship.PATERNAL_HALF_BROTHER;
            case "приемная мать", "foster mom", "foster mother" -> Relationship.FOSTER_MUM;
            case "приемный отец", "foster father" -> Relationship.FOSTER_DAD;
            case "близкая подруга" -> Relationship.CLOSE_FRIEND;
            case "школьная подруга" -> Relationship.SCHOOL_FRIEND;
            case "подруга по переписке", "penpal" -> Relationship.PEN_PAL;
            case "wife's friend" -> Relationship.WIFES_FEMALE_FRIEND;
            case "husband's friend" -> Relationship.HUSBANDS_MALE_FRIEND;
            case "хороший знакомый", "хорошая знакомая" -> Relationship.GOOD_ACQUAINTANCE;
            case "знакомая семьи" -> Relationship.FAMILY_ACQUAINTANCE;
            case "давняя знакомая" -> Relationship.OLD_ACQUAINTANCE;
            case "интернет-знакомая" -> Relationship.ONLINE_ACQUAINTANCE;
            case "друг подруги", "подруга подруги" -> Relationship.FRIEND_OF_FRIEND;
            case "подруга ребенка" -> Relationship.CHILDS_FRIEND;
            case "родитель подруги ребенка" -> Relationship.CHILDS_FRIENDS_PARENT;
            case "бывшая соседка", "former neighbor" -> Relationship.FORMER_NEIGHBOUR;
            case "соседка детства", "childhood neighbor" -> Relationship.CHILDHOOD_NEIGHBOUR;
            case "подруга по играм" -> Relationship.GAMING_FRIEND;
            case "бывшая коллега" -> Relationship.FORMER_COLLEAGUE;
            case "соосновательница", "cofounder" -> Relationship.COFOUNDER;
            case "mom", "mother" -> Relationship.MUM;
            case "father" -> Relationship.DAD;
            default -> throw new IllegalArgumentException();
        };
    }
}
