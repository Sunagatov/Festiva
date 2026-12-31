package com.festiva.user.api;

import com.festiva.friend.entity.Friend;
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

    /** Reuse the menu language lookup. Only a previously blocked chat needs a write. */
    public Lang privateInteraction(long userId, long at) {
        var pref = userPreferenceRepository.findById(userId).orElse(null);
        if (pref == null) return UserPreference.DEFAULT_LANG;
        if (pref.telegramBlocked()) telegramAccess(userId, at, false);
        return pref.getLang() == null ? UserPreference.DEFAULT_LANG : pref.getLang();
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

    private boolean hasFriends(long userId) {
        return mongo.exists(Query.query(Criteria.where("telegramUserId").is(userId)), Friend.class);
    }

    public String beginHolidaySetup(long userId, long startedAt) {
        if (userPreferenceRepository.existsById(userId) || hasFriends(userId)) return null;
        var token = new org.bson.types.ObjectId().toHexString();
        var pref = new UserPreference();
        pref.setTelegramUserId(userId);
        // A new private /start supersedes older blocks retained in the delivery journal.
        if (startedAt > 0) pref.setTelegramAccess(new UserPreference.TelegramAccess(startedAt, false));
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

    /** Recover legacy rejections and interrupted preference writes, without editing receipts. */
    public void restoreTelegramBlocks() {
        record Outcome(long millis, boolean blocked) {}
        var latest = new java.util.HashMap<Long, Outcome>();
        var receipts = mongo.getCollection("reminder_occurrences")
                .find(com.mongodb.client.model.Filters.in("state", "BLOCKED", "ACCEPTED"))
                .projection(com.mongodb.client.model.Projections.include("state", "outcomeAt", "attempted"));
        long now = System.currentTimeMillis();
        for (var row : receipts) {
            if (!Boolean.TRUE.equals(row.get("attempted")) || !(row.get("outcomeAt") instanceof Long at)
                    || at <= 0 || at > now || !(row.get("_id") instanceof String key)) continue;
            int end = key.indexOf(':');
            if (end < 1) continue;
            long user;
            try { user = Long.parseLong(key, 0, end, 10); }
            catch (NumberFormatException malformed) { continue; }
            var next = new Outcome(at, "BLOCKED".equals(row.get("state")));
            latest.merge(user, next, (a, b) -> a.millis() > b.millis() ? a : b);
        }
        latest.forEach((user, last) -> {
            if (!last.blocked()) return;
            long at = last.millis() / 1000;
            var pref = userPreferenceRepository.findById(user).orElse(null);
            if (pref == null || pref.getTelegramAccess() == null || pref.getTelegramAccess().at() < at)
                telegramAccess(user, at, true);
        });
    }

    /** Private Telegram membership changes and confirmed reminder rejections use the same clock. */
    public synchronized void telegramAccess(long user, long at, boolean blocked) {
        if (user <= 0 || at <= 0) return;
        var owner = Criteria.where("telegramUserId").is(user);
        var current = new Criteria().orOperator(Criteria.where("telegramAccess").is(null),
                Criteria.where("telegramAccess.at").lte(at));
        var query = Query.query(owner).addCriteria(current);
        var access = new UserPreference.TelegramAccess(at, blocked);
        if (!blocked) {
            // Remember an explicit unblock even when its earlier block was missed.
            // Never create a preference before onboarding or after account deletion.
            mongo.updateFirst(query, Update.update("telegramAccess", access), UserPreference.class);
            return;
        }
        // A historical receipt or a late membership change must not recreate a deleted account.
        if (!userPreferenceRepository.existsById(user) && !hasFriends(user)) return;
        try {
            mongo.upsert(query, preferenceUpdate("telegramAccess", access), UserPreference.class);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // A newer private interaction already won the race with this older block.
            if (!mongo.exists(Query.query(owner).addCriteria(Criteria.where("telegramAccess.at").gt(at)),
                    UserPreference.class)) throw conflict;
        }
    }

    public void markLastNotifiedDate(long userId, LocalDate date) {
        var owner = Query.query(Criteria.where("telegramUserId").is(userId));
        if (mongo.updateFirst(owner, Update.update("lastNotifiedDate", date), UserPreference.class)
                .getMatchedCount() == 0) {
            markLegacyRecipient(userId, date);
        }
    }

    // Only owners with friends can need a first preference after a send. Account deletion
    // removes friends first. Serialize the check and insert with the final preference removal.
    private synchronized void markLegacyRecipient(long userId, LocalDate date) {
        if (hasFriends(userId)) updatePreference(userId, "lastNotifiedDate", date);
    }

    public synchronized void deletePreferences(long userId) {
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
