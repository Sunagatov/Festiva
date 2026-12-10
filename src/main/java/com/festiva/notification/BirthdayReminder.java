package com.festiva.notification;

import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.UserPreference;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class BirthdayReminder {

    @Value("${telegram.bot.username}")
    private String botUsername;

    @Value("${festiva.reminder.startup-check.enabled:true}")
    private boolean startupCheckEnabled;

    @Value("${festiva.reminder.schedule.enabled:true}")
    private boolean scheduleEnabled;

    private static final Map<Long, String> TEMPLATE_KEYS = Map.of(
            0L, Messages.NOTIFY_TODAY,
            1L, Messages.NOTIFY_TOMORROW,
            7L, Messages.NOTIFY_WEEK
    );

    private static final Map<Long, String> TEMPLATE_KEYS_NO_YEAR = Map.of(
            0L, Messages.NOTIFY_TODAY_NO_YEAR,
            1L, Messages.NOTIFY_TOMORROW_NO_YEAR,
            7L, Messages.NOTIFY_WEEK_NO_YEAR
    );

    private final FriendService friendService;
    private final NotificationSender notificationSender;
    private final UserPreferenceService userPreferenceService;
    private final ReminderMetrics reminderMetrics;

    @PostConstruct
    public void checkBirthdaysOnStartup() {
        if (!startupCheckEnabled) {
            return;
        }

        try {
            checkBirthdaysForHour(ZonedDateTime.now(ZoneId.of("UTC")), "startup");
        } catch (Exception e) {
            log.atWarn()
                    .setMessage("birthday_reminder_startup_check_failed")
                    .setCause(e)
                    .log();
        }
    }

    @Scheduled(cron = "0 */15 * * * *", zone = "UTC")
    public void checkBirthdays() {
        if (!scheduleEnabled) {
            return;
        }

        checkBirthdaysForHour(ZonedDateTime.now(ZoneId.of("UTC")), "scheduled");
    }

    void checkBirthdaysForHour(ZonedDateTime utcNow) {
        checkBirthdaysForHour(utcNow, "manual");
    }

    void checkBirthdaysForHour(ZonedDateTime utcNow, String trigger) {
        var sample = reminderMetrics.start();
        ReminderRunStats stats = new ReminderRunStats();
        boolean completed = false;
        try {
            Instant startedAt = Instant.now();
            List<Long> userIds = friendService.getAllUserIds();
            stats.scannedUsers = userIds.size();

            Map<Long, UserPreference> prefByUser = userPreferenceService.findByUserIds(userIds);
            Map<Long, List<Friend>> friendsByUser = friendService.getFriendsByUserIds(userIds);

            userIds.forEach(userId -> {
                MDC.put("userId", String.valueOf(userId));
                try {
                    processUser(userId, prefByUser.get(userId), friendsByUser.getOrDefault(userId, List.of()),
                            utcNow, "scheduled".equals(trigger), stats);
                } catch (RuntimeException failure) {
                    // A malformed retained record or one user's persistence
                    // failure must not suppress reminders for every later user.
                    stats.processingFailures++;
                    log.atError()
                            .setMessage("birthday_reminder_user_processing_failed")
                            .addKeyValue("userId", userId)
                            .addKeyValue("reason", failure.getClass().getSimpleName())
                            .log();
                } finally {
                    MDC.remove("userId");
                }
            });

            log.atInfo()
                    .setMessage("birthday_reminder_check_completed")
                    .addKeyValue("trigger", trigger)
                    .addKeyValue("scannedUsers", stats.scannedUsers)
                    .addKeyValue("processedUsers", stats.processedUsers)
                    .addKeyValue("notifiedUsers", stats.notifiedUsers)
                    .addKeyValue("notificationsSent", stats.notificationsSent)
                    .addKeyValue("notificationFailures", stats.notificationFailures)
                    .addKeyValue("processingFailures", stats.processingFailures)
                    .addKeyValue("invalidTimezones", stats.invalidTimezones)
                    .addKeyValue("durationMs", ChronoUnit.MILLIS.between(startedAt, Instant.now()))
                    .log();
            completed = true;
        } finally {
            reminderMetrics.complete(sample, completed && stats.notificationFailures == 0 && stats.invalidTimezones == 0 && stats.processingFailures == 0,
                    stats.notificationsSent, stats.notificationFailures);
        }
    }

    private void processUser(long userId, UserPreference pref, List<Friend> friends, ZonedDateTime utcNow,
                             boolean scheduledRun, ReminderRunStats stats) {
        ZoneId zone = resolveZone(userId, pref, stats);
        if (zone == null) {
            return;
        }

        ZonedDateTime userNow = utcNow.withZoneSameInstant(zone);
        // Quarter-hour UTC ticks cover current IANA offsets, including :30 and :45.
        // Only the local hour boundary sends; startup catch-up retains its existing hour window.
        if ((scheduledRun && userNow.getMinute() != 0) || !shouldNotify(pref, userNow)) {
            return;
        }
        stats.processedUsers++;

        LocalDate today = userNow.toLocalDate();
        Lang lang = pref != null && pref.getLang() != null ? pref.getLang() : UserPreference.DEFAULT_LANG;

        int due = 0;
        int sent = 0;
        for (Friend friend : friends) {
            DeliveryResult result = checkAndNotify(userId, friend, today, lang, stats);
            if (result == DeliveryResult.RECIPIENT_UNAVAILABLE) {
                reminderMetrics.recordUnavailableRecipient();
                return;
            }
            if (result != DeliveryResult.NOT_DUE) {
                due++;
            }
            if (result == DeliveryResult.SENT) {
                sent++;
            }
        }
        if (due > 0 && sent == due) {
            userPreferenceService.markLastNotifiedDate(userId, today);
            stats.notifiedUsers++;
        }
    }

    private ZoneId resolveZone(long userId, UserPreference pref, ReminderRunStats stats) {
        String tz = pref != null && pref.getTimezone() != null ? pref.getTimezone() : UserPreference.DEFAULT_TIMEZONE;
        try {
            return ZoneId.of(tz);
        } catch (java.time.DateTimeException e) {
            stats.invalidTimezones++;
            log.atWarn()
                    .setMessage("birthday_reminder_timezone_invalid")
                    .addKeyValue("userId", userId)
                    .addKeyValue("timezone", tz)
                    .setCause(e)
                    .log();
            return null;
        }
    }

    private boolean shouldNotify(UserPreference pref, ZonedDateTime userNow) {
        int notifyHour = pref != null && pref.getNotifyHour() >= 0 && pref.getNotifyHour() <= 23 ? pref.getNotifyHour() : 9;
        if (notifyHour != userNow.getHour()) {
            return false;
        }
        LocalDate today = userNow.toLocalDate();
        return !today.equals(pref != null ? pref.getLastNotifiedDate() : null);
    }

    private DeliveryResult checkAndNotify(long userId, Friend friend, LocalDate today, Lang lang, ReminderRunStats stats) {
        if (!friend.isNotifyEnabled()) {
            return DeliveryResult.NOT_DUE;
        }

        long daysUntil = ChronoUnit.DAYS.between(today, friend.nextBirthday(today));

        Map<Long, String> templates = friend.hasYear() ? TEMPLATE_KEYS : TEMPLATE_KEYS_NO_YEAR;
        String key = templates.get(daysUntil);
        if (key == null) {
            return DeliveryResult.NOT_DUE;
        }

        RuntimeException failure = null;
        try {
            String message = buildReminderMessage(friend, today, lang, key);
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    if (notificationSender.send(userId, message)) {
                        stats.notificationsSent++;
                        return DeliveryResult.SENT;
                    }
                } catch (NotificationSender.RecipientUnavailableException blocked) {
                    return DeliveryResult.RECIPIENT_UNAVAILABLE;
                } catch (RuntimeException retryable) {
                    failure = retryable;
                }
            }
        } catch (RuntimeException renderingFailure) {
            failure = renderingFailure;
        }
        stats.notificationFailures++;
        log.atError()
                .setMessage("birthday_reminder_notification_failed")
                .addKeyValue("userId", userId)
                .addKeyValue("friendId", friend.getId())
                .addKeyValue("daysUntil", daysUntil)
                .setCause(failure)
                .log();
        return DeliveryResult.FAILED;
    }

    private String buildReminderMessage(Friend friend, LocalDate today, Lang lang, String key) {
        String escapedName = HtmlEscaper.escape(friend.getName());

        if (lang == Lang.EN) {
            if (friend.hasYear()) {
                return Messages.get(lang, key, escapedName, Messages.yearsRu(lang, friend.getNextAge(today)), botUsername);
            }
            return Messages.get(lang, key, escapedName, botUsername);
        }

        if (friend.hasYear()) {
            return Messages.get(lang, key,
                    escapedName,
                    friend.getRelationship() != null ? " " + friend.getRelationship().label(lang) : "",
                    friend.getZodiac(),
                    Messages.yearsRu(lang, friend.getNextAge(today)),
                    botUsername);
        }

        return Messages.get(lang, key,
                escapedName,
                friend.getRelationship() != null ? " " + friend.getRelationship().label(lang) : "",
                friend.getZodiac(),
                botUsername);
    }

    private static final class ReminderRunStats {
        private int scannedUsers;
        private int processedUsers;
        private int notifiedUsers;
        private int notificationsSent;
        private int notificationFailures;
        private int processingFailures;
        private int invalidTimezones;
    }

    private enum DeliveryResult {
        NOT_DUE,
        SENT,
        RECIPIENT_UNAVAILABLE,
        FAILED
    }
}
