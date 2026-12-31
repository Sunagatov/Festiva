package com.festiva.notification;

import com.festiva.user.UserPreferenceRepository;
import com.festiva.user.api.UserPreferenceService;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RecipientAvailabilityTest extends ReminderTestSupport {
    private UserPreferenceService preferences() {
        var repository = new MongoRepositoryFactory(mongo).getRepository(UserPreferenceRepository.class);
        return new UserPreferenceService(repository, mongo);
    }

    private void restart() {
        prefs = preferences();
        reminder = new BirthdayReminder(friends, sender, prefs, new ReminderMetrics(meters), new ReminderJournal(mongo));
    }

    @Test void aBlockIsUndeliveredAndStopsOtherPlansWithoutLeavingThemPending() {
        restart();
        prefs.setNotifyHour(1L, 9);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("a"), friend("b"))));
        when(sender.send(anyLong(), anyString(), any())).thenThrow(new NotificationSender.RecipientUnavailableException());
        scan();
        var receipts = mongo.getCollection("reminder_occurrences");
        assertThat(receipts.countDocuments(new Document("state", "BLOCKED").append("attempted", true))).isOne();
        assertThat(receipts.countDocuments(new Document("state", "SUPPRESSED_BLOCKED").append("attempted", false))).isOne();
        assertThat(evidence()).containsEntry("scanSuccess", true).containsEntry("missingReminders", 0L)
                .containsEntry("blockedReminders", 1L).containsEntry("unresolvedReminders", 0L);
        restart();
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("another"))));
        scan();
        verify(sender).send(anyLong(), anyString(), any());
        assertThat(receipts.countDocuments()).isEqualTo(2);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).getLastNotifiedDate()).isNull();
        receipts.updateOne(new Document("state", "BLOCKED"), new Document("$set", new Document("state", "UNKNOWN")));
        assertThat((Long) evidence().get("missingReminders")).isPositive();
    }

    @Test void onlyCompleteHistoricalBlocksCanExplainAFailedScan() {
        var scan = journal.start("scheduled", java.time.Instant.now());
        var plan = new ReminderJournal.Coverage();
        for (var state : List.of("ACCEPTED", "BLOCKED")) {
            String id = journal.decision(scan, 1, friend(state), date, "UTC", "EXPECTED");
            plan.planned.add(id);
            assertThat(journal.claim(id)).isTrue();
            journal.outcome(id, state);
        }
        journal.complete(scan, false, 2, 1, 1, plan);
        // The old format predates the unavailable counter.
        mongo.getCollection("reminder_scans").updateOne(new Document(), new Document("$unset", new Document("unavailable", "")));
        assertThat(evidence()).containsEntry("unresolvedFailedScans", 0L).containsEntry("unresolvedReminders", 0L)
                .containsEntry("blockedReminders", 1L).containsEntry("missingReminders", 0L);
        var scans = mongo.getCollection("reminder_scans");
        assertThat(scans.find().first().getString("state")).isEqualTo("FAILED");
        scans.updateOne(new Document(), new Document("$set", new Document("failures", 2)));
        assertThat(evidence()).containsEntry("unresolvedFailedScans", 1L);
        mongo.getCollection("reminder_occurrences").deleteOne(new Document("state", "BLOCKED"));
        assertThat((Long) evidence().get("missingReminders")).isPositive();
    }

    @Test void aBlockCannotMaskAnAmbiguousSend() {
        restart();
        when(friends.getAllUserIds()).thenReturn(List.of(1L, 2L));
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("a")), 2L, List.of(friend("b"))));
        when(sender.send(eq(1L), anyString(), any())).thenThrow(new NotificationSender.RecipientUnavailableException());
        when(sender.send(eq(2L), anyString(), any())).thenReturn(false);
        scan();
        assertThat(evidence()).containsEntry("scanSuccess", false).containsEntry("unresolvedFailedScans", 1L)
                .containsEntry("unresolvedReminders", 1L).containsEntry("blockedReminders", 1L);
    }

    @Test void recoverABlockOnRestartAndResumeOnlyAfterANewerInteraction() {
        restart();
        prefs.setNotifyHour(1L, 10);
        var scan = journal.start("scheduled", java.time.Instant.now());
        var id = journal.decision(scan, 1, friend("prior"), date, "UTC", "EXPECTED");
        assertThat(journal.claim(id)).isTrue();
        journal.outcome(id, "BLOCKED");
        prefs.restoreTelegramBlocks();
        var blocked = prefs.findByUserIds(List.of(1L)).get(1L);
        assertThat(blocked.telegramBlocked()).isTrue();
        assertThat(blocked.effectiveNotifyHour()).isEqualTo(10);
        long at = blocked.getTelegramAccess().at();
        prefs.telegramAccess(1, at - 1, false);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isTrue();
        prefs.privateInteraction(1, at + 1);
        restart();
        prefs.restoreTelegramBlocks();
        prefs.telegramAccess(1, at, true);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isFalse();
        assertThat(journal.state(id)).isEqualTo("BLOCKED");
        prefs.deletePreferences(1L);
        prefs.restoreTelegramBlocks();
        assertThat(prefs.findByUserIds(List.of(1L))).isEmpty();
        prefs.telegramAccess(2, at, false);
        assertThat(prefs.findByUserIds(List.of(2L))).isEmpty();
    }

    @Test void aLateAcceptedSendCannotRecreateDeletedPreferences() {
        restart();
        prefs.setNotifyHour(1L, 9);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("inflight"))));
        when(sender.send(anyLong(), anyString(), any())).thenAnswer(call -> {
            // Account removal completed while the Telegram request was in flight.
            prefs.deletePreferences(1L);
            return true;
        });
        scan();
        assertThat(journal.state(ReminderJournal.occurrence(1L, "inflight", date, 0))).isEqualTo("ACCEPTED");
        assertThat(prefs.findByUserIds(List.of(1L))).isEmpty();
        assertThat(prefs.beginHolidaySetup(1L, 1234)).isNotNull();
    }

    @Test void freshOnboardingAfterDeletionOutranksAnOldBlockOnRestart() {
        restart();
        var rows = mongo.getCollection("reminder_occurrences");
        rows.insertOne(new Document("_id", "1:prior").append("attempted", true)
                .append("outcomeAt", 1000L).append("state", "BLOCKED"));
        prefs.setLanguage(1L, com.festiva.i18n.Lang.EN);
        prefs.restoreTelegramBlocks();
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isTrue();
        prefs.deletePreferences(1L);
        assertThat(prefs.beginHolidaySetup(1L, 1234)).isNotNull();
        restart();
        prefs.restoreTelegramBlocks();
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isFalse();
        assertThat(journal.state("1:prior")).isEqualTo("BLOCKED");

        // A delayed /start from before a confirmed rejection cannot override it.
        rows.insertOne(new Document("_id", "1:later").append("attempted", true)
                .append("outcomeAt", 1235000L).append("state", "BLOCKED"));
        prefs.restoreTelegramBlocks();
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isTrue();
    }

    @Test void laterAcceptanceIsStrongerThanAnOldRejection() {
        restart();
        prefs.setNotifyHour(1L, 10);
        var rows = mongo.getCollection("reminder_occurrences");
        for (String state : List.of("BLOCKED", "ACCEPTED")) {
            long at = state.equals("BLOCKED") ? 1000L : 2000L;
            rows.insertOne(new Document("_id", "1:" + state).append("attempted", true)
                    .append("outcomeAt", at).append("state", state));
        }
        prefs.restoreTelegramBlocks();
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isFalse();
    }

    @Test void aLegacyOwnerWithoutPreferencesCanUnblockWithoutChangingTheirBirthdaySettings() {
        var contact = friend("legacy");
        contact.setTelegramUserId(1);
        mongo.insert(contact);
        restart();
        prefs.telegramAccess(1, 100, true);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isTrue();
        prefs.telegramAccess(1, 101, false);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isFalse();
        assertThat(mongo.getCollection("friends").countDocuments()).isOne();
    }

    @Test void sameWindowAfterUnblockDoesNotReplanOldAttemptsOrCloseTheDay() {
        restart();
        prefs.setNotifyHour(1L, 9);
        var first = friend("first");
        var skipped = friend("skipped");
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(first, skipped)));
        when(sender.send(anyLong(), anyString(), any()))
                .thenThrow(new NotificationSender.RecipientUnavailableException()).thenReturn(true);
        scan();
        var access = prefs.findByUserIds(List.of(1L)).get(1L).getTelegramAccess();
        prefs.privateInteraction(1, access.at() + 1);
        restart();
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(first, skipped, friend("new"))));
        scan();
        verify(sender, times(2)).send(anyLong(), anyString(), any());
        assertThat(evidence()).containsEntry("missingReminders", 0L).containsEntry("unresolvedFailedScans", 0L)
                .containsEntry("blockedReminders", 1L).containsEntry("skippedBlockedReminders", 1L);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).getLastNotifiedDate()).isNull();
    }

    @Test void explicitUnblockProtectsAgainstOutOfOrderBlocksEvenIfThePauseWasMissed() {
        restart();
        prefs.setNotifyHour(1L, 10);
        prefs.telegramAccess(1, 200, false);
        prefs.telegramAccess(1, 100, true);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isFalse();
        prefs.telegramAccess(1, 201, true);
        assertThat(prefs.findByUserIds(List.of(1L)).get(1L).telegramBlocked()).isTrue();
    }

    @Test void anAlreadyAcceptedReminderStillCountsWhenANewBlockStopsDelivery() {
        restart();
        prefs.setNotifyHour(1L, 9);
        var accepted = friend("accepted");
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(accepted)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true)
                .thenThrow(new NotificationSender.RecipientUnavailableException());
        scan();
        // Simulate a restart before the daily marker was persisted.
        mongo.getCollection("user_preferences").updateOne(new Document("_id", 1L),
                new Document("$unset", new Document("lastNotifiedDate", "")));
        restart();
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("new"), accepted)));
        scan();
        verify(sender, times(2)).send(anyLong(), anyString(), any());
        assertThat(evidence()).containsEntry("blockedReminders", 1L).containsEntry("missingReminders", 0L)
                .containsEntry("unresolvedFailedScans", 0L);
    }
}
