package com.festiva.notification;

import com.festiva.MongoFixture;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.FriendCardHandler;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.UserPreference;
import com.festiva.i18n.Lang;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReminderJournalTest extends ReminderTestSupport {
    @Test void partialFailureThenRestartDoesNotResendAcceptedOrAmbiguousOccurrence() {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("a"), friend("b"))));
        when(sender.send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true).thenReturn(false);
        scan();
        assertThat(mongo.getCollection("reminder_occurrences").countDocuments()).isEqualTo(2);
        assertThat(evidence().get("unresolvedReminders")).isEqualTo(1L);
        reminder = new BirthdayReminder(friends, sender, prefs, new ReminderMetrics(meters), new ReminderJournal(mongo));
        scan();
        verify(sender, times(2)).send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any());
        assertThat(evidence().get("scanSuccess")).isEqualTo(false);
        assertThat(evidence().toString()).doesNotContain("Private", "fixture_bot", "localDate", "zone", "friend");
    }
    @Test void interruptedClaimIsNeverReclaimedEvenByConcurrentWorkers() throws Exception {
        String scan = journal.start("scheduled", Instant.now());
        String id = journal.decision(scan, 1, friend("a"), date, "UTC", "EXPECTED");
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> claims = new ArrayList<>();
            for (int i=0;i<20;i++) claims.add(pool.submit(() -> journal.claim(id)));
            int won=0; for(var claim:claims) if(claim.get()) won++;
            assertThat(won).isEqualTo(1);
        }
        assertThat(new ReminderJournal(mongo).claim(id)).isFalse();
        assertThat(evidence().get("unfinishedScans")).isEqualTo(1L);
        assertThat(evidence().get("unresolvedReminders")).isEqualTo(1L);
    }
    @Test void quietScanSucceedsAndDatabaseFailureRecoversByActualRead() {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of());
        scan();
        assertThat(evidence()).containsEntry("databaseOk", true).containsEntry("scanSuccess", true)
                .containsEntry("unresolvedReminders", 0L);
        MongoTemplate broken = mock(MongoTemplate.class);
        when(broken.findOne(any(), eq(Friend.class))).thenThrow(new IllegalStateException("secret database address"));
        Map<String,Object> failed = new BotEvidenceEndpoint(broken, meters).evidence();
        assertThat(failed).containsEntry("databaseOk", false).containsEntry("databaseReadAt", 0);
        assertThat(failed.toString()).doesNotContain("secret");
        assertThat(evidence()).containsEntry("databaseOk", true);
    }
    @Test void missedTickRetainsGapEvenAfterSuccessfulQuietScan() {
        String first = journal.start("scheduled", date.atTime(8, 30).toInstant(ZoneOffset.UTC));
        journal.complete(first, true, 0, 0, 0, new ReminderJournal.Coverage());
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of()); scan();
        assertThat(evidence().get("scanCoverageGaps")).isEqualTo(1L);
    }
    @Test void invalidZoneFailsAndProviderFailureIsNeverRetried() {
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L, new UserPreference(1, Lang.EN, 9, "Bad/Zone", null)));
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("a"))));
        scan(); verifyNoInteractions(sender);
        assertThat(evidence().get("scanSuccess")).isEqualTo(false);
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of());
        when(sender.send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any())).thenThrow(new RuntimeException("private provider response"));
        scan(); scan(); verify(sender, times(1)).send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any());
        assertThat(evidence().get("unresolvedReminders")).isEqualTo(1L);
    }
    @Test void localDatesAndFallBackOverlapShareOneOccurrence() {
        Friend f = friend("dst"); f.setBirthMonth(10); f.setBirthDay(25);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(f)));
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L, new UserPreference(1, Lang.EN, 1, "Europe/London", null)));
        when(sender.send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        // Both 01:00 instants on the autumn overlap represent the same user-local reminder occurrence.
        for (int hour : new int[]{0,1}) reminder.checkBirthdaysForHour(
                ZonedDateTime.of(2026,10,25,hour,0,0,0,ZoneOffset.UTC), "scheduled");
        verify(sender, times(1)).send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any());
        Document d = mongo.getCollection("reminder_decisions").find().first();
        assertThat(d.getString("localDate")).isEqualTo("2026-10-25");
        assertThat(d.getString("zone")).isEqualTo("Europe/London");
    }
    @Test void missingOccurrenceIsUnknownEvidenceEvenAfterPreviouslyAcceptedSend() {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L,List.of(friend("a"))));
        when(sender.send(anyLong(),anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        scan();
        mongo.getCollection("reminder_occurrences").deleteMany(new Document());
        assertThat(evidence()).containsEntry("scanSuccess",true).containsEntry("missingReminders",1L);
    }
    @Test void laterQuietSuccessCannotRecoverAFailedScanWhoseExpectedSetWasIncomplete() {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L,List.of(friend("a"))));
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L,new UserPreference(1,Lang.EN,9,"Bad/Zone",null)));
        scan();
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of());
        reminder.checkBirthdaysForHour(date.atTime(9,15).atZone(ZoneOffset.UTC),"scheduled");
        assertThat(evidence()).containsEntry("scanSuccess",true).containsEntry("unresolvedFailedScans",1L);
        verifyNoInteractions(sender);
    }
    @Test void scheduledJitterDoesNotCreateFalseMissingTicks() {
        String first = journal.start("scheduled", Instant.parse("2026-12-11T09:00:00.001Z"));
        journal.complete(first,true,0,0,0, new ReminderJournal.Coverage());
        String second = journal.start("scheduled", Instant.parse("2026-12-11T09:15:00.999Z"));
        journal.complete(second,true,0,0,0, new ReminderJournal.Coverage());
        assertThat(evidence().get("scanCoverageGaps")).isEqualTo(0L);
    }
    @Test void nonexistentSpringLocalHourMovesToFirstValidTimeOnce() {
        Friend f = friend("spring"); f.setBirthMonth(3); f.setBirthDay(29);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L,List.of(f)));
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L,new UserPreference(1,Lang.EN,1,"Europe/London",null)));
        when(sender.send(anyLong(),anyString(),any())).thenReturn(true);
        for(int minute=0;minute<=180;minute+=15) reminder.checkBirthdaysForHour(
                Instant.parse("2026-03-29T00:00:00Z").plusSeconds(minute*60L).atZone(ZoneOffset.UTC),"scheduled");
        verify(sender).send(anyLong(), anyString(), any());
        assertThat(mongo.getCollection("reminder_scans").find(new Document("expected", 1)).first()
                .getLong("tickAt")).isEqualTo(Instant.parse("2026-03-29T01:00:00Z").toEpochMilli());
        assertThat(evidence()).containsEntry("unresolvedReminders",0L).containsEntry("scanCoverageGaps",0L);
    }
    @Test void restoreOpensBirthdayDataAndPreservesDeduplicationWithoutStartingABot() throws Exception {
        Friend f = friend("restore");
        f.setReminderMask(ReminderInterval.TODAY.bit);
        f.setNote("Synthetic note");
        mongo.save(f);
        mongo.save(new UserPreference(1, Lang.EN, 9, "UTC", null));
        for (String name : List.of("user_sessions", "friend_workflow_sessions", "pending_imports", "festiva_ai_usage"))
            mongo.getCollection(name).insertOne(new Document("_id", "fixture").append("fixture", true));
        String scan = journal.start("scheduled", Instant.now());
        String occurrence = journal.decision(scan,1,f,date,"UTC","EXPECTED");
        assertThat(journal.claim(occurrence)).isTrue(); journal.outcome(occurrence,"ACCEPTED");
        assertThat(journal.snooze(occurrence, date.atTime(12, 0).toInstant(ZoneOffset.UTC))).isTrue();
        assertThat(MongoFixture.MONGO.execInContainer("mongodump", "--db=" + mongo.getDb().getName(), "--archive=/tmp/fixture.archive").getExitCode()).isZero();
        assertThat(MongoFixture.MONGO.execInContainer("mongorestore", "--archive=/tmp/fixture.archive", "--nsFrom=" + mongo.getDb().getName() + ".*", "--nsTo=restored_test.*", "--drop").getExitCode()).isZero();
        MongoTemplate restored = new MongoTemplate(client, "restored_test");
        for (String name : List.of("friends", "user_preferences", "user_sessions", "friend_workflow_sessions",
                "pending_imports", "festiva_ai_usage", "reminder_scans", "reminder_decisions", "reminder_occurrences"))
            assertThat(restored.getCollection(name).countDocuments()).as(name).isPositive();
        Friend recovered = restored.findById("restore", Friend.class);
        assertThat(recovered.nextBirthday(date)).isEqualTo(date);
        assertThat(recovered.getNote()).isEqualTo("Synthetic note");
        assertThat(ReminderInterval.due(recovered, restored.findById(1L, UserPreference.class), date))
                .isEqualTo(ReminderInterval.TODAY);
        assertThat(restored.getCollection("reminder_occurrences").find().first())
                .containsEntry("followUp", "PENDING");
        assertThat(new ReminderJournal(restored).state(occurrence)).isEqualTo("ACCEPTED");
        assertThat(new ReminderJournal(restored).claim(occurrence)).isFalse();
        verifyNoInteractions(sender);
        restored.getDb().drop(); MongoFixture.MONGO.execInContainer("rm", "/tmp/fixture.archive");
    }

    @Test void monthEndAndLeapObservationUseCalendarMonthsWithPersonalReplacement() {
        var f = new Friend("Test", null, 3, 31);
        var pref = new UserPreference(1, Lang.EN, 9, "UTC", null);
        assertThat(ReminderInterval.due(f, pref, LocalDate.of(2026, 2, 28))).isNull();
        pref.setReminderMask(ReminderInterval.ALL);
        for (int year : List.of(2024, 2025)) {
            assertThat(ReminderInterval.due(f, pref, YearMonth.of(year, 2).atEndOfMonth()))
                    .isEqualTo(ReminderInterval.MONTH);
        }
        var leap = new Friend("Leap", null, 2, 29);
        assertThat(ReminderInterval.due(leap, pref, LocalDate.of(2025, 1, 28))).isEqualTo(ReminderInterval.MONTH);
        f.setReminderMask(ReminderInterval.THREE.bit);
        assertThat(ReminderInterval.due(f, pref, LocalDate.of(2026, 3, 28))).isEqualTo(ReminderInterval.THREE);
        assertThat(ReminderInterval.due(f, pref, LocalDate.of(2026, 3, 30))).isNull();
        assertThat(ReminderInterval.due(f, pref, LocalDate.of(2026, 3, 31))).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void newIntervalsHaveDistinctReceiptsAtLocalHourAndNoNotesInReminders(Lang lang) {
        var f = friend("test");
        f.setNote("PrivateNote");
        var other = new Friend("Unknown year", null, 12, 11);
        other.setId("unknown");
        var pref = new UserPreference(1, lang, 0, "Asia/Kathmandu", null, ReminderInterval.ALL);
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L, pref));
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(f, other)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        for (int lead : List.of(30, 7, 3, 1, 0)) {
            var tick = date.minusDays(lead).atStartOfDay(ZoneId.of(pref.getTimezone())).withZoneSameInstant(ZoneOffset.UTC);
            reminder.checkBirthdaysForHour(tick, "scheduled");
            reminder.checkBirthdaysForHour(tick, "scheduled");
            assertThat(journal.state(ReminderJournal.occurrence(1, "test", date, lead))).isEqualTo("ACCEPTED");
        }
        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        var actions = org.mockito.ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(sender, times(10)).send(eq(1L), body.capture(), actions.capture());
        assertThat(body.getAllValues()).allSatisfy(text -> assertThat(text)
                .doesNotContain("PrivateNote", "notify_", "%s", "t.me/", "Festiva", "👉")
                .doesNotEndWith("\n"));
        assertThat(actions.getAllValues()).allSatisfy(markup -> {
            var card = markup.getKeyboard().getFirst().getFirst();
            assertThat(card.getText()).isEqualTo(lang == Lang.EN ? "👤 Card" : "👤 Карточка");
            assertThat(card.getCallbackData()).startsWith("FC:open:");
        });
        assertThat(body.getAllValues().getFirst()).contains(lang == Lang.EN ? "one month" : "месяц");
        assertThat(body.getAllValues().get(4)).contains(lang == Lang.EN ? "three days" : "3 дня");
        assertThat(evidence()).containsEntry("unresolvedReminders", 0L);
    }

    private SnoozeHandler withBirthday(boolean accepted) {
        var f = friend("test");
        f.setTelegramUsername("example_contact");
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(f)));
        when(friends.findOwnedFriend("test", 1)).thenReturn(Optional.of(f));
        when(prefs.getTimezone(1)).thenReturn("UTC");
        when(prefs.reminderMask(1)).thenReturn(null);
        when(sender.send(anyLong(), anyString(), any())).thenReturn(accepted).thenReturn(false);
        scan();
        return new SnoozeHandler(friends, prefs, journal);
    }

    @Test void explicitSnoozeSurvivesRestartAndCannotRetryAnUncertainFollowUp() {
        var handler = withBirthday(true);
        var keyboard = org.mockito.ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(sender).send(eq(1L), anyString(), keyboard.capture());
        var actions = keyboard.getValue().getKeyboard();
        assertThat(actions.getFirst().getFirst().getUrl()).isEqualTo("https://t.me/example_contact");
        String pick = actions.get(1).getFirst().getCallbackData();
        Instant tap = date.atTime(9, 4).toInstant(ZoneOffset.UTC);
        var menu = handler.handle(pick, 1, Lang.EN, tap);
        assertThat(menu.markup.getKeyboard().getFirst().getFirst().getText()).isEqualTo("10:15");
        String target = menu.markup.getKeyboard().getFirst().getFirst().getCallbackData();
        assertThat(handler.handle(target, 2, Lang.EN, tap).markup).isNull();
        assertThat(handler.handle(target, 1, Lang.EN, tap.plusSeconds(86400)).markup).isNull();
        assertThat(handler.handle(target, 1, Lang.EN, tap).text).contains("10:15");
        assertThat(handler.handle(target, 1, Lang.EN, tap).markup).isNull();
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L, new UserPreference(1, Lang.EN, 9, "UTC", date)));
        var restarted = new BirthdayReminder(friends, sender, prefs, new ReminderMetrics(meters), new ReminderJournal(mongo));
        var tick = date.atTime(10, 15).atZone(ZoneOffset.UTC);
        restarted.checkBirthdaysForHour(tick.minusMinutes(15), "scheduled");
        verify(sender).send(anyLong(), anyString(), any());
        restarted.checkBirthdaysForHour(tick, "scheduled");
        assertThat(evidence()).containsEntry("unresolvedReminders", 1L).containsEntry("scanSuccess", false);
        String parent = ReminderJournal.occurrence(1, "test", date, 0);
        assertThat(journal.state(parent)).isEqualTo("ACCEPTED");
        assertThat(journal.state(parent + ":snooze")).isEqualTo("UNKNOWN");
        restarted.checkBirthdaysForHour(tick, "scheduled");
        restarted.checkBirthdaysForHour(tick.plusMinutes(15), "scheduled");
        verify(sender, times(2)).send(anyLong(), anyString(), any());
        assertThat(journal.snooze(parent, tick.plusHours(1).toInstant())).isFalse();
        assertThat(evidence()).containsEntry("unresolvedReminders", 1L);
    }

    @Test void congratulationsCancelsPendingSnoozeAndRejectsOldButtons() {
        var handler = withBirthday(true);
        String parent = ReminderJournal.occurrence(1, "test", date, 0);
        var target = date.atTime(10, 0).atZone(ZoneOffset.UTC);
        assertThat(journal.snooze(parent, target.toInstant())).isTrue();
        var done = handler.handle("SZ:done:test:" + date.toEpochDay(), 1, Lang.RU, target.minusMinutes(15).toInstant());
        assertThat(done.text).contains("больше не напомню");
        assertThat(journal.snooze(parent, target.toInstant())).isFalse();
        reminder.checkBirthdaysForHour(target, "scheduled");
        verify(sender).send(anyLong(), anyString(), any());
    }

    @Test void ambiguousOriginalNeverQualifiesForSnoozeEvenWithForgedCallback() {
        var handler = withBirthday(false);
        var target = date.atTime(10, 0).atZone(ZoneOffset.UTC);
        String data = "SZ:" + target.toEpochSecond() + ":test:" + date.toEpochDay();
        assertThat(handler.handle(data, 1, Lang.RU, target.minusMinutes(30).toInstant()).markup).isNull();
        reminder.checkBirthdaysForHour(target, "scheduled");
        verify(sender).send(anyLong(), anyString(), any());
        assertThat(evidence()).containsEntry("unresolvedReminders", 1L);
    }

    @Test void mutingBeforeTheSnoozeIsDueSuppressesItsDelivery() {
        withBirthday(true);
        var parent = ReminderJournal.occurrence(1, "test", date, 0);
        var tick = date.atTime(10, 0).atZone(ZoneOffset.UTC);
        assertThat(journal.snooze(parent, tick.toInstant())).isTrue();
        var person = friends.findOwnedFriend("test", 1).orElseThrow();
        person.setNotifyEnabled(false);
        reminder.checkBirthdaysForHour(tick, "scheduled");
        person.setNotifyEnabled(true);
        reminder.checkBirthdaysForHour(tick.plusMinutes(15), "scheduled");
        verify(sender).send(anyLong(), anyString(), any());
        assertThat(mongo.getCollection("reminder_occurrences").find().first()).containsEntry("followUp", "DISABLED");
    }

    @Test void invalidRecordDoesNotCreateAFebruaryReminderOrSuppressOtherBirthdays() {
        Friend bad = friend("bad");
        bad.setBirthMonth(2);
        bad.setBirthDay(31);
        Friend leap = new Friend("Leap", null, 2, 29);
        leap.setId("leap");
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(bad, leap)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        var tick = ZonedDateTime.parse("2027-02-28T09:00:00Z");
        reminder.checkBirthdaysForHour(tick, "scheduled");
        verify(sender).send(eq(1L), contains("Leap"), any());
        verifyNoMoreInteractions(sender);
        verify(prefs, never()).markLastNotifiedDate(anyLong(), any());
        assertThat(evidence()).containsEntry("scanSuccess", false);
        assertThat(mongo.getCollection("reminder_occurrences").countDocuments()).isOne();
        bad.setBirthDay(28);
        reminder.checkBirthdaysForHour(tick.plusSeconds(2), "scheduled");
        verify(sender).send(eq(1L), contains("Private synthetic name"), any());
        verifyNoMoreInteractions(sender);
        verify(prefs).markLastNotifiedDate(1L, tick.toLocalDate());
    }

    @Test void snoozeCardAndOldButtonsRespectTheCurrentBirthdayDaySetting() {
        var handler = withBirthday(true);
        var friend = friends.findOwnedFriend("test", 1).orElseThrow();
        var dates = mock(UserDateService.class);
        when(dates.todayFor(1)).thenReturn(date);
        var cards = new FriendCardHandler(journal, friends, null, dates, prefs, null, mock(UserStateService.class));
        var tap = date.atTime(9, 4).toInstant(ZoneOffset.UTC);
        String suffix = ":test:" + date.toEpochDay();
        String pick = "SZ:pick" + suffix;
        String target = handler.handle(pick, 1, Lang.EN, tap).markup.getKeyboard().getFirst().getFirst().getCallbackData();

        for (Lang lang : Lang.values()) {
            when(prefs.reminderMask(1)).thenReturn(ReminderInterval.WEEK.bit);
            for (Integer personal : Arrays.asList(null, ReminderInterval.MONTH.bit)) {
                friend.setReminderMask(personal);
                if (personal != null) when(prefs.reminderMask(1)).thenReturn(ReminderInterval.DEFAULT);
                var card = cards.handle("FC:open:test:TODAY_PAGE_0", 1, lang);
                assertThat(card.markup.getKeyboard()).flatExtracting(row -> row)
                        .noneMatch(button -> pick.equals(button.getCallbackData()));
                for (String action : List.of(pick, "SZ:back" + suffix, target))
                    assertThat(handler.handle(action, 1, lang, tap).markup).isNull();
                assertThat(journal.canSnooze(1, "test", date)).isTrue();
            }
        }

        when(prefs.reminderMask(1)).thenReturn(ReminderInterval.WEEK.bit);
        friend.setReminderMask(ReminderInterval.TODAY.bit);
        assertThat(cards.handle("FC:open:test:TODAY_PAGE_0", 1, Lang.EN).markup.getKeyboard())
                .flatExtracting(row -> row).anyMatch(button -> pick.equals(button.getCallbackData()));
        assertThat(handler.handle(target, 1, Lang.EN, tap).markup).isNotNull();
        friend.setReminderMask(null);
        assertThat(handler.handle("SZ:done" + suffix, 1, Lang.EN, tap).markup).isNotNull();
        verify(sender).send(anyLong(), anyString(), any());
    }

    @Test void staleSnoozeMenusCannotOfferAnUnavailableFollowUp() {
        var handler = withBirthday(true);
        var tap = date.atTime(9, 4).toInstant(ZoneOffset.UTC);
        var parent = ReminderJournal.occurrence(1, "test", date, 0);
        assertThat(journal.congratulated(parent)).isTrue();
        for (Lang lang : Lang.values()) {
            for (String action : List.of("pick", "back")) {
                assertThat(handler.handle("SZ:" + action + ":test:" + date.toEpochDay(), 1, lang, tap).markup).isNull();
            }
        }
        verify(sender).send(anyLong(), anyString(), any());
    }
}
