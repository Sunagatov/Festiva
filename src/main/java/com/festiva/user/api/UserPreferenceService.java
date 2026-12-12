package com.festiva.user.api;

import com.festiva.i18n.Lang;
import com.festiva.notification.ReminderInterval;
import com.festiva.user.UserPreference;
import com.festiva.user.UserPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class UserPreferenceService {

    private static final String LANGUAGE_FIELD = "lang";
    private static final String NOTIFY_HOUR_FIELD = "notifyHour";
    private static final String TIMEZONE_FIELD = "timezone";

    private final UserPreferenceRepository userPreferenceRepository;
    private final MongoTemplate mongo;

    public Lang getLanguage(long userId) {
        return userPreferenceRepository.findById(userId)
                .map(UserPreference::getLang)
                .orElse(UserPreference.DEFAULT_LANG);
    }

    public void setLanguage(long userId, Lang lang) {
        updatePreference(userId, LANGUAGE_FIELD, lang);
    }

    public int getNotifyHour(long userId) {
        return userPreferenceRepository.findById(userId)
                .map(UserPreference::getNotifyHour)
                .orElse(9);
    }

    public Integer reminderMask(long userId) {
        return userPreferenceRepository.findById(userId).map(UserPreference::getReminderMask).orElse(null);
    }

    public void setReminderMask(long userId, int mask) {
        updatePreference(userId, "reminderMask", ReminderInterval.checked(mask));
    }

    public void setNotifyHour(long userId, int hour) {
        updatePreference(userId, NOTIFY_HOUR_FIELD, hour);
    }

    public String getTimezone(long userId) {
        return userPreferenceRepository.findById(userId)
                .map(UserPreference::getTimezone)
                .orElse(UserPreference.DEFAULT_TIMEZONE);
    }

    public void setTimezone(long userId, String timezone) {
        updatePreference(userId, TIMEZONE_FIELD, timezone);
    }

    public Map<Long, UserPreference> findByUserIds(List<Long> userIds) {
        return userPreferenceRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserPreference::getTelegramUserId, pref -> pref));
    }

    public void markLastNotifiedDate(long userId, LocalDate date) {
        updatePreference(userId, "lastNotifiedDate", date);
    }

    public void deletePreferences(long userId) {
        userPreferenceRepository.deleteById(userId);
    }

    private void updatePreference(long userId, String field, Object value) {
        // The settings worker and reminder scheduler run independently. Saving a
        // whole snapshot can overwrite a concurrent setting or completion marker.
        Update update = new Update().set(field, value);
        if (!LANGUAGE_FIELD.equals(field)) update.setOnInsert(LANGUAGE_FIELD, UserPreference.DEFAULT_LANG);
        if (!NOTIFY_HOUR_FIELD.equals(field)) update.setOnInsert(NOTIFY_HOUR_FIELD, 9);
        if (!TIMEZONE_FIELD.equals(field)) update.setOnInsert(TIMEZONE_FIELD, UserPreference.DEFAULT_TIMEZONE);
        mongo.upsert(Query.query(Criteria.where("telegramUserId").is(userId)), update, UserPreference.class);
    }
}
