package com.festiva.notification;

import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.holiday.HolidaySettings;
import com.festiva.holiday.HolidayViews;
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
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import org.springframework.core.convert.ConversionException;
import org.springframework.data.mapping.MappingException;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class BirthdayReminder {

    @Value("${festiva.reminder.startup-check.enabled:true}")
    private boolean startupCheckEnabled;

    @Value("${festiva.reminder.schedule.enabled:true}")
    private boolean scheduleEnabled;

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
            var recipients = new LinkedHashSet<>(friendService.getAllUserIds());
            recipients.addAll(userPreferenceService.holidaySubscribers());
            List<Long> userIds = List.copyOf(recipients);
            stats.scannedUsers = userIds.size();

            var prefByUser = preferences(userIds);
            Map<Long, List<Friend>> friendsByUser = friendService.getFriendsByUserIds(userIds);

            int loaded = friendsByUser.values().stream().mapToInt(List::size).sum();
            if (friendService.incompleteReminderRead(loaded)) {
                stats.processingFailures++;
                log.error("birthday_reminder_incomplete_read");
            }
            boolean scheduled = "scheduled".equals(trigger);
            var slot = scheduled ? ReminderJournal.slot(utcNow.toInstant()).atZone(utcNow.getZone()) : utcNow;
            userIds.forEach(userId -> {
                try {
                    processUser(userId, prefByUser.apply(userId), friendsByUser.getOrDefault(userId, List.of()),
                            slot, scheduled, stats, scan);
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

            if (scheduled && stats.processingFailures == 0 && stats.invalidTimezones == 0) {
                journal.closeObsoleteSnoozes(scan, slot.toInstant());
            }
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
            int accepted = stats.notificationsSent + stats.alreadyAccepted;
            int failures = stats.notificationFailures + stats.invalidTimezones + stats.processingFailures;
            boolean success = completed && failures == 0 && accepted + stats.coverage.unavailable == stats.expected;
            try {
                journal.complete(scan, success, stats.expected, accepted, failures, stats.coverage);
            } catch (RuntimeException unavailable) {
                success = false;
                log.error("birthday_reminder_journal_completion_failed");
                throw new IllegalStateException("REMINDER_JOURNAL_UNAVAILABLE");
            } finally {
                reminderMetrics.complete(sample, success, stats.notificationsSent, stats.notificationFailures);
            }
        }
    }

    private LongFunction<UserPreference> preferences(List<Long> users) {
        try {
            return userPreferenceService.findByUserIds(users)::get;
        } catch (ConversionException | MappingException malformed) {
            // Retry only decoding failures individually, inside the per-user error boundary.
            return user -> userPreferenceService.findByUserIds(List.of(user)).get(user);
        }
    }

    private static boolean inWindow(ZonedDateTime now, int hour, boolean scheduled) {
        // Move a nonexistent spring hour forward. Use the earlier offset on an overlap.
        var target = now.toLocalDate().atTime(hour, 0).atZone(now.getZone());
        var precision = scheduled ? ChronoUnit.MINUTES : ChronoUnit.HOURS;
        return now.truncatedTo(precision).equals(target.truncatedTo(precision));
    }

    private void processUser(long userId, UserPreference pref, List<Friend> friends, ZonedDateTime utcNow,
                             boolean scheduledRun, ReminderRunStats stats, String scan) {
        if (pref != null && pref.telegramBlocked()) {
            stats.coverage.suppressed++;
            return;
        }
        ZoneId zone = resolveZone(pref, stats);
        if (zone == null) {
            return;
        }

        ZonedDateTime userNow = utcNow.withZoneSameInstant(zone);
        // Quarter-hour UTC ticks cover current IANA offsets, including :30 and :45.
        // Only the local hour boundary sends; startup catch-up retains its existing hour window.
        LocalDate today = userNow.toLocalDate();
        Lang lang = pref != null && pref.getLang() != null ? pref.getLang() : UserPreference.DEFAULT_LANG;
        var birthdays = planBirthdays(userId, pref, friends, userNow, scheduledRun, stats, scan);
        List<EventDelivery> events = List.of();
        try {
            events = eventDecisions(userId, pref, userNow, scheduledRun, lang, scan, stats);
        } catch (RuntimeException invalidEvent) {
            // Preserve already planned birthday deliveries and fail the scan.
            stats.processingFailures++;
            log.error("holiday_decision_failed");
        }
        if (!birthdays.dayOpen() && birthdays.deliveries().isEmpty() && events.isEmpty()) return;
        stats.processedUsers++;
        int due = 0;
        int sent = 0;
        for (Delivery delivery : birthdays.deliveries()) {
            DeliveryResult result = checkAndNotify(userId, delivery, today, lang, stats);
            if (result == DeliveryResult.RECIPIENT_UNAVAILABLE) {
                stopForBlockedRecipient(userId, scan, stats);
                return;
            }
            if (!delivery.snooze()) {
                due++;
                if (result == DeliveryResult.SENT) sent++;
            }
        }
        if (birthdays.valid() && due > 0 && sent == due) {
            userPreferenceService.markLastNotifiedDate(userId, today);
            stats.notifiedUsers++;
        }
        // A birthday completion marker must never suppress a holiday (or vice versa).
        if (!events.isEmpty()) deliverEvents(userId, new HolidayViews(lang, today, pref.getHolidays()), events, friends, stats, scan);
    }

    private record Delivery(Friend friend, ReminderInterval interval, String occurrence, boolean snooze) {}
    private record BirthdayPlan(List<Delivery> deliveries, boolean valid, boolean dayOpen) {}

    private BirthdayPlan planBirthdays(long userId, UserPreference pref, List<Friend> friends, ZonedDateTime userNow,
                                       boolean scheduledRun, ReminderRunStats stats, String scan) {
        LocalDate today = userNow.toLocalDate();
        int notifyHour = pref == null ? UserPreference.DEFAULT_NOTIFY_HOUR : pref.effectiveNotifyHour();
        boolean outsideWindow = !inWindow(userNow, notifyHour, scheduledRun);
        boolean alreadyNotified = pref != null && today.equals(pref.getLastNotifiedDate());
        var deliveries = new ArrayList<Delivery>();
        // Plan actionable reminders before sending. A snooze is independent of the regular daily marker.
        boolean birthdaysValid = true;
        for (Friend friend : friends) {
            long lead;
            String id;
            ReminderInterval interval;
            try {
                LocalDate birthday = friend.nextBirthday(today);
                lead = ChronoUnit.DAYS.between(today, birthday);
                id = ReminderJournal.occurrence(userId, friend.getId(), birthday, lead);
                interval = ReminderInterval.due(friend, pref, today);
            } catch (IllegalArgumentException invalid) {
                // A corrupt date or mask must not suppress other birthdays or close the day.
                birthdaysValid = false;
                stats.processingFailures++;
                log.error("birthday_reminder_invalid_record");
                continue;
            }
            boolean snooze = scheduledRun && lead == 0 && journal.takeSnooze(id, userNow.toInstant(),
                    friend.isNotifyEnabled() && interval == ReminderInterval.TODAY, scan);
            if (!snooze && outsideWindow) {
                stats.coverage.outsideHour++;
                continue;
            }
            if (!snooze && interval == null) {
                stats.coverage.outsideDate++;
                continue;
            }
            String reason = "EXPECTED";
            if (!snooze && alreadyNotified) reason = "DAY_SUPPRESSED";
            else if (!snooze && !friend.isNotifyEnabled()) reason = "DISABLED";

            String occurrence = snooze ? id + ":snooze" : id;
            journal.decision(scan, userId, friend, today, userNow.getZone().getId(), reason, occurrence);
            if (!"EXPECTED".equals(reason)) {
                stats.coverage.suppressed++;
                continue;
            }
            stats.expected++;
            stats.coverage.planned.add(occurrence);
            deliveries.add(new Delivery(friend, interval, occurrence, snooze));
        }
        return new BirthdayPlan(deliveries, birthdaysValid, !outsideWindow && !alreadyNotified);
    }

    private void deliverEvents(long user, HolidayViews view, List<EventDelivery> events,
                               List<Friend> friends, ReminderRunStats stats, String scan) {
        // Only combine events with the same target date. Keep a separate claim and outcome per occurrence.
        var dates = new java.util.LinkedHashMap<LocalDate, List<EventDelivery>>();
        for (var event : events) {
            if ("ACCEPTED".equals(journal.state(event.occurrence()))) stats.alreadyAccepted++;
            else dates.computeIfAbsent(event.event().date(), ignored -> new ArrayList<>()).add(event);
        }
        // Eight bounded titles and buttons fit inside Telegram's message limits.
        for (var group : dates.values()) {
            for (int start = 0; start < group.size(); start += 8) {
                var claimed = new ArrayList<EventDelivery>();
                for (var event : group.subList(start, Math.min(start + 8, group.size()))) {
                    if (journal.claim(event.occurrence())) claimed.add(event);
                    else stats.notificationFailures++;
                }
                if (claimed.isEmpty()) continue;
                var message = view.reminders(claimed.stream().map(EventDelivery::event).toList(),
                        claimed.getFirst().lead(), friends);
                var ids = claimed.stream().map(EventDelivery::occurrence).toList();
                if (sendClaimed(user, ids, message.text, message.markup, stats) == DeliveryResult.RECIPIENT_UNAVAILABLE) {
                    stopForBlockedRecipient(user, scan, stats);
                    return;
                }
            }
        }
    }

    private void stopForBlockedRecipient(long user, String scan, ReminderRunStats stats) {
        reminderMetrics.recordUnavailableRecipient();
        userPreferenceService.telegramAccess(user, Instant.now().getEpochSecond(), true);
        stats.coverage.unavailable += journal.suppressAfterBlock(scan, user);
    }

    private record EventDelivery(HolidaySettings.Event event, int lead, String occurrence) {}

    private List<EventDelivery> eventDecisions(long user, UserPreference pref, ZonedDateTime now,
                                               boolean scheduled, Lang lang, String scan, ReminderRunStats stats) {
        var settings = pref == null ? null : pref.getHolidays();
        if (settings == null || settings.enabled().isEmpty()) return List.of();
        var today = now.toLocalDate();
        if (!inWindow(now, settings.effectiveHour(pref.effectiveNotifyHour()), scheduled)) return List.of();
        var due = new ArrayList<EventDelivery>();
        var selection = settings.upcoming(today, lang);
        if (selection.invalidCount() > 0) {
            stats.processingFailures += selection.invalidCount();
            log.error("holiday_invalid_record");
        }
        for (var event : selection.events()) {
            int lead = (int) ChronoUnit.DAYS.between(today, event.date());
            if (!settings.leads().contains(lead)) {
                stats.coverage.outsideDate++;
                continue;
            }
            String occurrence = journal.eventDecision(scan, user, event.id(), event.date(), lead, today,
                    now.getZone().getId(), settings.isPaused() ? "DISABLED" : "EXPECTED");
            if (settings.isPaused()) stats.coverage.suppressed++;
            else {
                stats.expected++;
                stats.coverage.planned.add(occurrence);
                due.add(new EventDelivery(event, lead, occurrence));
            }
        }
        return due;
    }

    private ZoneId resolveZone(UserPreference pref, ReminderRunStats stats) {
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

    private DeliveryResult checkAndNotify(long userId, Delivery delivery, LocalDate today, Lang lang,
                                          ReminderRunStats stats) {
        Friend friend = delivery.friend();
        String occurrence = delivery.occurrence();
        if ("ACCEPTED".equals(journal.state(occurrence))) {
            stats.alreadyAccepted++;
            return DeliveryResult.SENT;
        }
        String message;
        InlineKeyboardMarkup actions;
        try {
            String key = switch (delivery.interval()) {
                case MONTH -> "notify_month";
                case WEEK -> Messages.NOTIFY_WEEK;
                case THREE -> "notify_three";
                case TOMORROW -> Messages.NOTIFY_TOMORROW;
                case TODAY -> Messages.NOTIFY_TODAY;
            };
            message = buildReminderMessage(friend, today, lang, friend.hasYear() ? key : key + "_no_year");
            actions = SnoozeHandler.actions(friend, lang, today, !delivery.snooze() && delivery.interval() == ReminderInterval.TODAY);
        } catch (RuntimeException renderingFailure) {
            stats.notificationFailures++;
            return DeliveryResult.FAILED;
        }
        if (!journal.claim(occurrence)) {
            stats.notificationFailures++;
            return DeliveryResult.FAILED;
        }
        return sendClaimed(userId, List.of(occurrence), message, actions, stats);
    }

    private DeliveryResult sendClaimed(long userId, List<String> occurrences, String message,
                                       InlineKeyboardMarkup actions, ReminderRunStats stats) {
        String outcome;
        try {
            outcome = notificationSender.send(userId, message, actions) ? "ACCEPTED" : "UNKNOWN";
        } catch (NotificationSender.RecipientUnavailableException blocked) {
            outcome = "BLOCKED";
        } catch (NotificationSender.RejectedException rejected) {
            outcome = "FAILED";
        } catch (RuntimeException uncertain) {
            outcome = "UNKNOWN";
        }
        // If this write fails, SENDING remains unresolved and is never automatically reclaimed.
        for (String occurrence : occurrences) journal.outcome(occurrence, outcome);
        if ("ACCEPTED".equals(outcome)) {
            stats.notificationsSent += occurrences.size();
            return DeliveryResult.SENT;
        }
        if ("BLOCKED".equals(outcome)) {
            stats.coverage.unavailable += occurrences.size();
            return DeliveryResult.RECIPIENT_UNAVAILABLE;
        }
        stats.notificationFailures += occurrences.size();
        log.error("birthday_reminder_delivery_unresolved outcome={}", outcome);
        return DeliveryResult.FAILED;
    }

    private String buildReminderMessage(Friend friend, LocalDate today, Lang lang, String key) {
        String escapedName = HtmlEscaper.escape(friend.getName());

        if (lang == Lang.EN) {
            if (friend.hasYear()) {
                return Messages.get(lang, key, escapedName, Messages.yearsRu(lang, friend.getNextAge(today)));
            }
            return Messages.get(lang, key, escapedName);
        }

        if (friend.hasYear()) {
            return Messages.get(lang, key,
                    escapedName,
                    MessageBuilder.relationshipSuffix(lang, friend),
                    friend.getZodiac(),
                    Messages.yearsRu(lang, friend.getNextAge(today)));
        }

        return Messages.get(lang, key,
                escapedName,
                MessageBuilder.relationshipSuffix(lang, friend),
                friend.getZodiac());
    }

    private static final class ReminderRunStats {
        private final ReminderJournal.Coverage coverage = new ReminderJournal.Coverage();
        private int expected;
        private int scannedUsers;
        private int processedUsers;
        private int notifiedUsers;
        private int notificationsSent;
        private int alreadyAccepted;
        private int notificationFailures;
        private int processingFailures;
        private int invalidTimezones;
    }

    private enum DeliveryResult {
        SENT,
        RECIPIENT_UNAVAILABLE,
        FAILED
    }
}
