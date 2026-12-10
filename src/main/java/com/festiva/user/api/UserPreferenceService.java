package com.festiva.user.api;

import com.festiva.i18n.Lang;
import com.festiva.user.UserPreference;
import com.festiva.user.UserPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class UserPreferenceService {

    private final UserPreferenceRepository userPreferenceRepository;
    private final MongoTemplate mongo;

    public Lang getLanguage(long userId) {
        return userPreferenceRepository.findById(userId)
                .map(UserPreference::getLang)
                .orElse(UserPreference.DEFAULT_LANG);
    }

    public void setLanguage(long userId, Lang lang) {
        updatePreference(userId, "lang", lang);
    }

    public int getNotifyHour(long userId) {
        return userPreferenceRepository.findById(userId)
                .map(UserPreference::getNotifyHour)
                .orElse(9);
    }

    public void setNotifyHour(long userId, int hour) {
        updatePreference(userId, "notifyHour", hour);
    }

    public String getTimezone(long userId) {
        return userPreferenceRepository.findById(userId)
                .map(UserPreference::getTimezone)
                .orElse(UserPreference.DEFAULT_TIMEZONE);
    }

    public void setTimezone(long userId, String timezone) {
        updatePreference(userId, "timezone", timezone);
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
        if (!"lang".equals(field)) update.setOnInsert("lang", UserPreference.DEFAULT_LANG);
        if (!"notifyHour".equals(field)) update.setOnInsert("notifyHour", 9);
        if (!"timezone".equals(field)) update.setOnInsert("timezone", UserPreference.DEFAULT_TIMEZONE);
        mongo.upsert(Query.query(Criteria.where("telegramUserId").is(userId)), update, UserPreference.class);
    }
}
