package com.festiva.user;

import com.festiva.holiday.HolidaySettings;
import com.festiva.i18n.Lang;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
@Document(collection = "user_preferences")
@NoArgsConstructor
@SuppressWarnings("unused")
public class UserPreference {

    public static final String DEFAULT_TIMEZONE = "UTC";
    public static final Lang DEFAULT_LANG = Lang.EN;
    public static final int DEFAULT_NOTIFY_HOUR = 9;

    @Id
    private long telegramUserId;
    private Lang lang = DEFAULT_LANG;
    private int notifyHour = DEFAULT_NOTIFY_HOUR;
    private String timezone = DEFAULT_TIMEZONE;
    private java.time.LocalDate lastNotifiedDate;
    private Integer reminderMask;
    private HolidaySettings holidays;
    private TelegramAccess telegramAccess;

    public record TelegramAccess(long at, boolean blocked) {}

    public boolean telegramBlocked() {
        return telegramAccess != null && telegramAccess.blocked();
    }

    public int effectiveNotifyHour() {
        return notifyHour >= 0 && notifyHour < 24 ? notifyHour : DEFAULT_NOTIFY_HOUR;
    }

    public UserPreference(long user, Lang lang, int hour, String zone, java.time.LocalDate last, Integer mask) {
        this.telegramUserId = user;
        this.lang = lang;
        this.notifyHour = hour;
        this.timezone = zone;
        this.lastNotifiedDate = last;
        this.reminderMask = mask;
    }

    public UserPreference(long user, Lang lang, int hour, String zone, java.time.LocalDate last) {
        this(user, lang, hour, zone, last, null);
    }
}
