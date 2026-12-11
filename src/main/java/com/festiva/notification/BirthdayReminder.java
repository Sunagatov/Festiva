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
    private final ReminderJournal journal;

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
        String scan;
        try { scan = journal.start(trigger, utcNow.toInstant()); }
        catch (RuntimeException unavailable) {
            reminderMetrics.complete(sample, false, 0, 0);
            throw new IllegalStateException("REMINDER_JOURNAL_UNAVAILABLE");
        }
        try {
            Instant startedAt = Instant.now();
            List<Long> userIds = friendService.getAllUserIds();
            stats.scannedUsers = userIds.size();

            Map<Long, UserPreference> prefByUser = userPreferenceService.findByUserIds(userIds);
            Map<Long, List<Friend>> friendsByUser = friendService.getFriendsByUserIds(userIds);

            userIds.forEach(userId -> {
                try {
                    processUser(userId, prefByUser.get(userId), friendsByUser.getOrDefault(userId, List.of()),
                            utcNow, "scheduled".equals(trigger), stats, scan);
                } catch (RuntimeException failure) {
                    // A malformed retained record or one user's persistence
                    // failure must not suppress reminders for every later user.
                    stats.processingFailures++;
                    log.atError()
                            .setMessage("birthday_reminder_user_processing_failed")
                            .addKeyValue("reason", "processing_failure")
                            .log();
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
            boolean success = completed && stats.notificationFailures == 0 && stats.invalidTimezones == 0 && stats.processingFailures == 0;
            try {
                journal.complete(scan, success, stats.expected, stats.notificationsSent,
                        stats.notificationFailures + stats.invalidTimezones + stats.processingFailures);
            } catch (RuntimeException unavailable) {
                success = false;
                log.error("birthday_reminder_journal_completion_failed");
                throw new IllegalStateException("REMINDER_JOURNAL_UNAVAILABLE");
            } finally {
                reminderMetrics.complete(sample, success, stats.notificationsSent, stats.notificationFailures);
            }
        }
    }

    private void processUser(long userId, UserPreference pref, List<Friend> friends, ZonedDateTime utcNow,
                             boolean scheduledRun, ReminderRunStats stats, String scan) {
        ZoneId zone = resolveZone(userId, pref, stats);
        if (zone == null) {
            return;
        }

        ZonedDateTime userNow = utcNow.withZoneSameInstant(zone);
        // Quarter-hour UTC ticks cover current IANA offsets, including :30 and :45.
        // Only the local hour boundary sends; startup catch-up retains its existing hour window.
        String suppression = (scheduledRun && userNow.getMinute() != 0) || userNow.getHour() !=
                (pref != null && pref.getNotifyHour() >= 0 && pref.getNotifyHour() <= 23 ? pref.getNotifyHour() : 9)
                ? "NOT_DUE_HOUR" : !shouldNotify(pref, userNow) ? "DAY_SUPPRESSED" : null;
        // Persist the entire expected set before the first external send. A crash leaves explicit unfinished work.
        for (Friend friend : friends) {
            long lead = ChronoUnit.DAYS.between(userNow.toLocalDate(), friend.nextBirthday(userNow.toLocalDate()));
            String reason = suppression != null ? suppression : !friend.isNotifyEnabled() ? "DISABLED"
                    : !TEMPLATE_KEYS.containsKey(lead) ? "NOT_DUE_DATE" : "EXPECTED";
            journal.decision(scan, userId, friend, userNow.toLocalDate(), zone.getId(), reason);
            if ("EXPECTED".equals(reason)) stats.expected++;
        }
        if (suppression != null) return;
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

        String occurrence = ReminderJournal.occurrence(userId, friend.getId(), friend.nextBirthday(today), daysUntil);
        if ("ACCEPTED".equals(journal.state(occurrence))) return DeliveryResult.SENT;
        String message;
        try { message = buildReminderMessage(friend, today, lang, key); }
        catch (RuntimeException renderingFailure) {
            stats.notificationFailures++;
            return DeliveryResult.FAILED;
        }
        if (!journal.claim(occurrence)) {
            stats.notificationFailures++;
            return DeliveryResult.FAILED;
        }
        String outcome;
        try {
            outcome = notificationSender.send(userId, message) ? "ACCEPTED" : "UNKNOWN";
        } catch (NotificationSender.RecipientUnavailableException blocked) {
            outcome = "BLOCKED";
        } catch (NotificationSender.RejectedException rejected) {
            outcome = "FAILED";
        } catch (RuntimeException uncertain) {
            outcome = "UNKNOWN";
        }
        // If this write fails, SENDING remains unresolved and is never automatically reclaimed.
        journal.outcome(occurrence, outcome);
        if ("ACCEPTED".equals(outcome)) {
            stats.notificationsSent++;
            return DeliveryResult.SENT;
        }
        stats.notificationFailures++;
        log.error("birthday_reminder_delivery_unresolved outcome={}", outcome);
        return "BLOCKED".equals(outcome) ? DeliveryResult.RECIPIENT_UNAVAILABLE : DeliveryResult.FAILED;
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
        private int expected;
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
