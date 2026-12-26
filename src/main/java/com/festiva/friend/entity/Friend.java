package com.festiva.friend.entity;

import com.festiva.i18n.Lang;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Locale;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
@Document(collection = "friends")
@NoArgsConstructor
@CompoundIndex(name = "user_normalized_name", def = "{'telegramUserId': 1, 'normalizedName': 1}", unique = true)
@SuppressWarnings("unused")
public class Friend {

    @Id
    private String id;
    @Indexed
    private long telegramUserId;
    private String name;
    private String normalizedName;

    private Integer birthYear;
    private int birthMonth;
    private int birthDay;

    private boolean notifyEnabled = true;
    private Relationship relationship;
    private String customRelationship;
    private String note;
    private String telegramUsername;
    // null inherits the owner's intervals. notifyEnabled is still the per-person master switch.
    private Integer reminderMask;

    public Friend(String name, LocalDate birthDate) {
        this(name, birthDate.getYear(), birthDate.getMonthValue(), birthDate.getDayOfMonth());
    }

    public Friend(String name, LocalDate birthDate, Relationship relationship) {
        this(name, birthDate.getYear(), birthDate.getMonthValue(), birthDate.getDayOfMonth());
        this.relationship = relationship;
    }

    public Friend(String name, Integer year, int month, int day) {
        String sanitizedName = sanitizeName(name);
        this.name = sanitizedName;
        this.normalizedName = normalizeName(sanitizedName);

        validateBirthday(year, month, day);
        this.birthYear = year;
        this.birthMonth = month;
        this.birthDay = day;
    }

    public Friend(String name, Integer year, int month, int day, Relationship relationship) {
        this(name, year, month, day);
        this.relationship = relationship;
    }

    public void setRelationship(Relationship relationship) {
        this.relationship = relationship;
        this.customRelationship = null;
    }

    public void setCustomRelationship(String label) {
        if (!validCustomRelationship(label)) throw new IllegalArgumentException("Invalid relationship label");
        relationship = Relationship.OTHER;
        customRelationship = label.strip();
    }

    public static boolean validCustomRelationship(String label) {
        if (label == null || label.isBlank() || label.matches("(?s).*[\\p{Cc}\\p{Zl}\\p{Zp}].*")) return false;
        String value = label.strip();
        return value.codePointCount(0, value.length()) <= 32;
    }

    public String relationshipLabel(Lang lang) {
        if (relationship == null) return "";
        return customRelationship == null ? relationship.label(lang) : "✏️ " + customRelationship;
    }

    public static String sanitizeName(String name) {
        String sanitizedName = name == null ? null : name.trim();
        if (sanitizedName == null || sanitizedName.isBlank() || sanitizedName.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Friend name cannot be blank");
        }
        if (sanitizedName.length() > 100) {
            throw new IllegalArgumentException("Friend name cannot be longer than 100 characters");
        }
        return sanitizedName;
    }

    public static String normalizeName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    public void setName(String name) {
        this.name = name == null ? null : name.trim();
        this.normalizedName = normalizeName(this.name);
    }

    public boolean hasYear() {
        return birthYear != null;
    }

    public static MonthDay validateBirthday(Integer year, int month, int day) {
        try {
            return year == null ? MonthDay.of(month, day) : MonthDay.from(LocalDate.of(year, month, day));
        } catch (DateTimeException invalid) {
            throw new IllegalArgumentException("Invalid date", invalid);
        }
    }

    public MonthDay getBirthMonthDay() {
        return validateBirthday(birthYear, birthMonth, birthDay);
    }

    public LocalDate getBirthDate() {
        if (!hasYear()) {
            throw new IllegalStateException("Birth year is unknown");
        }
        return LocalDate.of(birthYear, birthMonth, birthDay);
    }

    public int getAge(LocalDate on) {
        if (!hasYear()) {
            throw new IllegalStateException("Cannot calculate age without birth year");
        }
        int age = on.getYear() - birthYear;
        return on.isBefore(birthdayInYear(on.getYear())) ? age - 1 : age;
    }

    public LocalDate nextBirthday(LocalDate from) {
        LocalDate next = birthdayInYear(from.getYear());
        if (next.isBefore(from)) {
            next = birthdayInYear(from.getYear() + 1);
        }
        return next;
    }

    public LocalDate birthdayInYear(int year) {
        // MonthDay observes Feb 29 on Feb 28 in common years. Other invalid dates must fail.
        return getBirthMonthDay().atYear(year);
    }

    public int getNextAge(LocalDate from) {
        if (!hasYear()) {
            throw new IllegalStateException("Cannot calculate age without birth year");
        }
        return nextBirthday(from).getYear() - birthYear;
    }

    private static final int[][] ZODIAC_ENDS = {{1,19},{2,18},{3,20},{4,19},{5,20},{6,20},{7,22},{8,22},{9,22},{10,22},{11,21},{12,21}};
    private static final String[] ZODIAC_SIGNS = {"♑","♒","♓","♈","♉","♊","♋","♌","♍","♎","♏","♐","♑"};

    public static String zodiacForMonthStart(int month) {
        return ZODIAC_SIGNS[month - 1];
    }

    public String getZodiac() {
        int m = birthMonth;
        int d = birthDay;
        int idx = d <= ZODIAC_ENDS[m - 1][1] ? m - 1 : m;
        return ZODIAC_SIGNS[idx];
    }
}
