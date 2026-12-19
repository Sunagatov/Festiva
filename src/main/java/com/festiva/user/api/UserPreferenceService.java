package com.festiva.user.api;

import com.festiva.holiday.HolidaySettings;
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
                .map(UserPreference::effectiveNotifyHour)
                .orElse(UserPreference.DEFAULT_NOTIFY_HOUR);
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

    public List<Long> holidaySubscribers() {
        return mongo.findDistinct(Query.query(Criteria.where("holidays.enabled.0").exists(true)),
                "_id", UserPreference.class, Long.class);
    }

    public HolidaySettings holidays(long userId) {
        return userPreferenceRepository.findById(userId).map(UserPreference::getHolidays)
                .orElseGet(HolidaySettings::new);
    }

    public String beginHolidaySetup(long userId) {
        if (userPreferenceRepository.existsById(userId) || mongo.exists(
                Query.query(Criteria.where("telegramUserId").is(userId)), com.festiva.friend.entity.Friend.class)) return null;
        var token = new org.bson.types.ObjectId().toHexString();
        var pref = new UserPreference();
        pref.setTelegramUserId(userId);
        var empty = new HolidaySettings();
        pref.setHolidays(new HolidaySettings(empty.enabled(), empty.personal(), empty.contacts(),
                empty.leads(), 1, false, null, token));
        try {
            userPreferenceRepository.insert(pref);
            return token;
        } catch (org.springframework.dao.DuplicateKeyException concurrentStart) {
            return null;
        }
    }

    public boolean saveHolidays(long userId, HolidaySettings settings) {
        var next = settings.nextRevision();
        var query = Query.query(Criteria.where("telegramUserId").is(userId));
        if (settings.revision() == 0) {
            query.addCriteria(Criteria.where("holidays").is(null));
            try {
                mongo.upsert(query, preferenceUpdate("holidays", next), UserPreference.class);
                return true;
            } catch (org.springframework.dao.DuplicateKeyException concurrentInsert) {
                return false;
            }
        }
        query.addCriteria(Criteria.where("holidays.revision").is(settings.revision()));
        return mongo.updateFirst(query, Update.update("holidays", next), UserPreference.class).getModifiedCount() == 1;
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
        mongo.upsert(Query.query(Criteria.where("telegramUserId").is(userId)), preferenceUpdate(field, value), UserPreference.class);
    }

    private Update preferenceUpdate(String field, Object value) {
        Update update = new Update().set(field, value);
        if (!LANGUAGE_FIELD.equals(field)) update.setOnInsert(LANGUAGE_FIELD, UserPreference.DEFAULT_LANG);
        if (!NOTIFY_HOUR_FIELD.equals(field)) update.setOnInsert(NOTIFY_HOUR_FIELD, UserPreference.DEFAULT_NOTIFY_HOUR);
        if (!TIMEZONE_FIELD.equals(field)) update.setOnInsert(TIMEZONE_FIELD, UserPreference.DEFAULT_TIMEZONE);
        return update;
    }
}
