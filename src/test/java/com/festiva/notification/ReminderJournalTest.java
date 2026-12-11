package com.festiva.notification;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.api.FriendService;
import com.festiva.metrics.TelegramPollingMetrics;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.user.UserPreference;
import com.festiva.i18n.Lang;
import com.mongodb.client.MongoClients;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Testcontainers
class ReminderJournalTest extends com.festiva.i18n.MessagesTestSupport {
    @Container static MongoDBContainer db = new MongoDBContainer("mongo:7.0");
    MongoTemplate mongo;
    ReminderJournal journal;
    FriendService friends;
    UserPreferenceService prefs;
    NotificationSender sender;
    BirthdayReminder reminder;
    SimpleMeterRegistry meters;
    final LocalDate date = LocalDate.of(2026, 12, 11);

    @BeforeEach void setup() {
        mongo = new MongoTemplate(MongoClients.create(db.getReplicaSetUrl()), "journal_test");
        mongo.getDb().drop();
        journal = new ReminderJournal(mongo);
        friends = mock(FriendService.class); prefs = mock(UserPreferenceService.class); sender = mock(NotificationSender.class);
        meters = new SimpleMeterRegistry(); new TelegramPollingMetrics(meters);
        reminder = new BirthdayReminder(friends, sender, prefs, new ReminderMetrics(meters), journal);
        org.springframework.test.util.ReflectionTestUtils.setField(reminder, "botUsername", "fixture_bot");
        when(friends.getAllUserIds()).thenReturn(List.of(1L));
        when(prefs.findByUserIds(List.of(1L))).thenReturn(Map.of());
    }
    Friend friend(String id) {
        Friend f = new Friend("Private synthetic name", date.minusYears(20)); f.setId(id); return f;
    }
    void scan() { reminder.checkBirthdaysForHour(date.atTime(9, 0).atZone(ZoneOffset.UTC), "scheduled"); }
    Map<String,Object> evidence() { return new BotEvidenceEndpoint(mongo, meters).evidence(); }

    @Test void partialFailureThenRestartDoesNotResendAcceptedOrAmbiguousOccurrence() {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("a"), friend("b"))));
        when(sender.send(anyLong(), anyString())).thenReturn(true).thenReturn(false);
        scan();
        assertThat(mongo.getCollection("reminder_occurrences").countDocuments()).isEqualTo(2);
        assertThat(evidence().get("unresolvedReminders")).isEqualTo(1L);
        reminder = new BirthdayReminder(friends, sender, prefs, new ReminderMetrics(meters), new ReminderJournal(mongo));
        scan();
        verify(sender, times(2)).send(anyLong(), anyString());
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
        journal.complete(first, true, 0, 0, 0);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of()); scan();
        assertThat(evidence().get("scanCoverageGaps")).isEqualTo(1L);
    }
    @Test void invalidZoneFailsAndProviderFailureIsNeverRetried() {
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L, new UserPreference(1, Lang.EN, 9, "Bad/Zone", null)));
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(friend("a"))));
        scan(); verifyNoInteractions(sender);
        assertThat(evidence().get("scanSuccess")).isEqualTo(false);
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of());
        when(sender.send(anyLong(), anyString())).thenThrow(new RuntimeException("private provider response"));
        scan(); scan(); verify(sender, times(1)).send(anyLong(), anyString());
        assertThat(evidence().get("unresolvedReminders")).isEqualTo(1L);
    }
    @Test void localDatesAndFallBackOverlapShareOneOccurrence() {
        Friend f = friend("dst"); f.setBirthMonth(10); f.setBirthDay(25);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(f)));
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L, new UserPreference(1, Lang.EN, 1, "Europe/London", null)));
        when(sender.send(anyLong(), anyString())).thenReturn(true);
        // Both 01:00 instants on the autumn overlap represent the same user-local reminder occurrence.
        for (int hour : new int[]{0,1}) reminder.checkBirthdaysForHour(
                ZonedDateTime.of(2026,10,25,hour,0,0,0,ZoneOffset.UTC), "scheduled");
        verify(sender, times(1)).send(anyLong(), anyString());
        Document d = mongo.getCollection("reminder_decisions").find().first();
        assertThat(d.getString("localDate")).isEqualTo("2026-10-25");
        assertThat(d.getString("zone")).isEqualTo("Europe/London");
    }
    @Test void missingOccurrenceIsUnknownEvidenceEvenAfterPreviouslyAcceptedSend() {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L,List.of(friend("a"))));
        when(sender.send(anyLong(),anyString())).thenReturn(true);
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
        journal.complete(first,true,0,0,0);
        String second = journal.start("scheduled", Instant.parse("2026-12-11T09:15:00.999Z"));
        journal.complete(second,true,0,0,0);
        assertThat(evidence().get("scanCoverageGaps")).isEqualTo(0L);
    }
    @Test void nonexistentSpringLocalHourDoesNotInventAnExpectedReminderOrCatchUpSend() {
        Friend f = friend("spring"); f.setBirthMonth(3); f.setBirthDay(29);
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L,List.of(f)));
        when(prefs.findByUserIds(anyList())).thenReturn(Map.of(1L,new UserPreference(1,Lang.EN,1,"Europe/London",null)));
        for(int minute=0;minute<=180;minute+=15) reminder.checkBirthdaysForHour(
                Instant.parse("2026-03-29T00:00:00Z").plusSeconds(minute*60L).atZone(ZoneOffset.UTC),"scheduled");
        verifyNoInteractions(sender);
        assertThat(evidence()).containsEntry("unresolvedReminders",0L).containsEntry("scanCoverageGaps",0L);
    }
    @Test void restoreOpensBirthdayDataAndPreservesDeduplicationWithoutStartingABot() throws Exception {
        Friend f = friend("restore"); mongo.save(f);
        mongo.save(new UserPreference(1, Lang.EN, 9, "UTC", null));
        for (String name : List.of("user_sessions", "friend_workflow_sessions", "pending_imports", "festiva_ai_usage"))
            mongo.getCollection(name).insertOne(new Document("_id", "fixture").append("fixture", true));
        String scan = journal.start("scheduled", Instant.now());
        String occurrence = journal.decision(scan,1,f,date,"UTC","EXPECTED");
        assertThat(journal.claim(occurrence)).isTrue(); journal.outcome(occurrence,"ACCEPTED");
        assertThat(db.execInContainer("mongodump", "--db=journal_test", "--archive=/tmp/fixture.archive").getExitCode()).isZero();
        assertThat(db.execInContainer("mongorestore", "--archive=/tmp/fixture.archive", "--nsFrom=journal_test.*", "--nsTo=restored_test.*", "--drop").getExitCode()).isZero();
        MongoTemplate restored = new MongoTemplate(MongoClients.create(db.getReplicaSetUrl()), "restored_test");
        for (String name : List.of("friends", "user_preferences", "user_sessions", "friend_workflow_sessions",
                "pending_imports", "festiva_ai_usage", "reminder_scans", "reminder_decisions", "reminder_occurrences"))
            assertThat(restored.getCollection(name).countDocuments()).as(name).isPositive();
        assertThat(restored.findById("restore", Friend.class).nextBirthday(date)).isEqualTo(date);
        assertThat(new ReminderJournal(restored).state(occurrence)).isEqualTo("ACCEPTED");
        assertThat(new ReminderJournal(restored).claim(occurrence)).isFalse();
        verifyNoInteractions(sender);
        restored.getDb().drop(); db.execInContainer("rm", "/tmp/fixture.archive");
    }
}
