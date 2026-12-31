package com.festiva.notification;

import com.festiva.friend.entity.Friend;
import com.festiva.user.UserPreference;

import java.time.LocalDate;

/** Stable storage bits. Month means one calendar month before the observed birthday. */
public enum ReminderInterval {
    MONTH(16), WEEK(4), THREE(8), TOMORROW(2), TODAY(1);

    public static final int DEFAULT = WEEK.bit | TOMORROW.bit | TODAY.bit;
    public static final int ALL = DEFAULT | MONTH.bit | THREE.bit;
    public final int bit;

    ReminderInterval(int bit) { this.bit = bit; }

    public boolean selected(int mask) {
        return (mask & bit) != 0;
    }

    public static int checked(int mask) {
        if (mask <= 0 || (mask & ~ALL) != 0) throw new IllegalArgumentException("Invalid intervals");
        return mask;
    }

    public static int effective(Integer personal, Integer global) {
        return checked(personal != null ? personal : global != null ? global : DEFAULT);
    }

    static ReminderInterval due(Friend friend, UserPreference pref, LocalDate today) {
        int mask = effective(friend.getReminderMask(), pref == null ? null : pref.getReminderMask());
        LocalDate birthday = friend.nextBirthday(today);
        for (var interval : values()) {
            if (!interval.selected(mask)) continue;
            LocalDate target = switch (interval) {
                case MONTH -> birthday.minusMonths(1);
                case WEEK -> birthday.minusDays(7);
                case THREE -> birthday.minusDays(3);
                case TOMORROW -> birthday.minusDays(1);
                case TODAY -> birthday;
            };
            if (today.equals(target)) return interval;
        }
        return null;
    }
}
