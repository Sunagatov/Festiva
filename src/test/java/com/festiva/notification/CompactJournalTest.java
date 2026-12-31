package com.festiva.notification;

import com.festiva.friend.entity.Friend;
import com.festiva.user.UserPreferenceRepository;
import com.festiva.user.api.UserPreferenceService;
import com.mongodb.client.MongoCollection;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CompactJournalTest extends ReminderTestSupport {
    private void subjects(Friend... values) {
        when(friends.getFriendsByUserIds(anyList())).thenReturn(Map.of(1L, List.of(values)));
    }

    private MongoCollection<Document> rows(String kind) {
        return mongo.getCollection("reminder_" + kind);
    }

    private void tick(int minute) {
        reminder.checkBirthdaysForHour(date.atStartOfDay(ZoneOffset.UTC).plusMinutes(minute), "scheduled");
    }

    @Test void quietDayHasFullCoverageWithoutIndividualDecisions() {
        var f = friend("quiet");
        f.setBirthMonth(5);
        subjects(f);
        for (int minute = 0; minute < 1440; minute += 15) tick(minute);
        assertThat(rows("scans").countDocuments(new Document("state","SUCCESS"))).isEqualTo(96);
        assertThat(rows("scans").countDocuments(new Document("outsideHour",1))).isEqualTo(95);
        assertThat(rows("scans").countDocuments(new Document("outsideDate",1))).isOne();
        assertThat(rows("decisions").countDocuments()).isZero();
        assertThat(rows("occurrences").countDocuments()).isZero();
        assertThat(evidence()).containsEntry("missingReminders",0L);
        verifyNoInteractions(sender);
    }

    @Test void deletingAQuietScanIsVisibleEvenAfterLaterSuccess() {
        tick(0);
        tick(15);
        tick(30);
        var middle = date.atTime(0, 15).toInstant(ZoneOffset.UTC).toEpochMilli();
        rows("scans").deleteOne(new Document("tickAt", middle));

        assertThat(evidence()).containsEntry("scanSuccess", true).containsEntry("scanCoverageGaps", 0L)
                .containsEntry("missingReminders", 1L);
        assertThat(ReminderEvidence.inspect(mongo.getDb()).missing()).isOne();
        verifyNoInteractions(sender);
    }

    @Test void recordedGapIsDifferentFromLostEvidenceAndSurvivesALaterScan() {
        tick(0);
        tick(30);
        tick(30);
        tick(45);
        assertThat(evidence()).containsEntry("scanCoverageGaps", 1L).containsEntry("missingReminders", 0L);
        verifyNoInteractions(sender);
    }

    @Test void delayedTickProcessesDueAndSuppressedSubjectsOnlyOnce() {
        var muted = friend("muted");
        muted.setNotifyEnabled(false);
        var distant = friend("distant");
        distant.setNotifyEnabled(false);
        distant.setBirthMonth(1);
        subjects(friend("due"), muted, distant);
        when(sender.send(anyLong(),anyString(),any())).thenReturn(true);
        tick(9 * 60 + 1);
        assertThat(rows("decisions").countDocuments()).isEqualTo(2);
        assertThat(rows("scans").find().first()).containsEntry("expected",1)
                .containsEntry("outsideDate",1).containsEntry("suppressed",1);
        tick(9 * 60 + 5);
        verify(sender).send(anyLong(),anyString(),any());
        assertThat(evidence()).containsEntry("missingReminders",0L);
    }

    @Test void missingReceiptNeverRecreatesAnUncertainClaim() {
        subjects(friend("due"));
        when(sender.send(anyLong(),anyString(),any())).thenReturn(false);
        scan();
        rows("occurrences").deleteMany(new Document());
        scan();
        verify(sender).send(anyLong(),anyString(),any());
        assertThat(rows("occurrences").countDocuments()).isZero();
        assertThat(evidence()).containsEntry("missingReminders",1L).containsEntry("scanSuccess",false);
    }

    @Test void summaryExposesLossOfBothExpectationAndReceipt() {
        subjects(friend("due"));
        when(sender.send(anyLong(),anyString(),any())).thenReturn(true);
        scan();
        rows("occurrences").deleteMany(new Document());
        rows("decisions").deleteMany(new Document());
        scan();
        verify(sender).send(anyLong(),anyString(),any());
        assertThat(evidence()).containsEntry("missingReminders",1L);
    }

    @Test void acceptedReceiptNeedsValidTimes() {
        subjects(friend("due"));
        when(sender.send(anyLong(),anyString(),any())).thenReturn(true);
        scan();
        for (long timestamp : List.of(0L, 1L, Long.MAX_VALUE)) {
            rows("occurrences").updateOne(new Document(), new Document("$set",new Document("outcomeAt", timestamp)));
            assertThat(evidence()).containsEntry("missingReminders",1L);
        }
    }

    @Test void interruptedAndObsoleteFollowUpsStayAccountedFor() {
        subjects(friend("a"),friend("b"));
        when(sender.send(anyLong(),anyString(),any())).thenReturn(true);
        scan();
        String parent = ReminderJournal.occurrence(1, "a", date, 0);
        var due = date.atTime(10,0).toInstant(ZoneOffset.UTC);
        assertThat(journal.snooze(parent, due)).isTrue();
        assertThat(journal.snooze(ReminderJournal.occurrence(1,"b",date,0),due)).isTrue();
        assertThat(journal.takeSnooze(parent,due,true,"interrupted")).isTrue();
        subjects();
        tick(600);
        assertThat(rows("occurrences").countDocuments(new Document("followUp","DISABLED"))).isOne();
        assertThat(evidence()).containsEntry("missingReminders",1L);
        verify(sender,times(2)).send(anyLong(),anyString(),any());
    }

    @Test void corruptPreferenceDoesNotSuppressHealthyUsers() {
        var repo = new MongoRepositoryFactory(mongo).getRepository(UserPreferenceRepository.class);
        var service = new UserPreferenceService(repo,mongo);
        service.setNotifyHour(1,9);
        mongo.getCollection("user_preferences").insertOne(new Document("_id",2L).append("notifyHour","invalid"));
        when(friends.getAllUserIds()).thenReturn(List.of(1L,2L));
        subjects(friend("ok"));
        when(sender.send(anyLong(),anyString(),any())).thenReturn(true);
        reminder = new BirthdayReminder(friends,sender,service,new ReminderMetrics(new SimpleMeterRegistry()),journal);
        scan();
        verify(sender).send(eq(1L),anyString(),any());
        assertThat(evidence()).containsEntry("scanSuccess",false);
    }

    @Test void missingInputFailsEvenWhenNoDecisionsAreDue() {
        subjects();
        when(friends.incompleteReminderRead(0)).thenReturn(true);
        scan();
        assertThat(evidence()).containsEntry("scanSuccess",false);
    }
}
