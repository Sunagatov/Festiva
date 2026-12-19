package com.festiva.user;

import com.festiva.holiday.HolidaySettings;
import com.festiva.i18n.Lang;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document(collection = "user_preferences")
@NoArgsConstructor
@SuppressWarnings("unused")
public class UserPreference {

    public static final String DEFAULT_TIMEZONE = "UTC";
    public static final Lang DEFAULT_LANG = Lang.EN;

    @Id
    private long telegramUserId;
    private Lang lang = DEFAULT_LANG;
    private int notifyHour = 9;
    private String timezone = DEFAULT_TIMEZONE;
    private java.time.LocalDate lastNotifiedDate;
    private Integer reminderMask;
    @lombok.ToString.Exclude
    private HolidaySettings holidays;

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
