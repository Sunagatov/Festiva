package com.festiva.notification;

import com.festiva.MongoFixture;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.api.FriendService;
import com.festiva.metrics.TelegramPollingMetrics;
import com.festiva.user.api.UserPreferenceService;
import com.mongodb.client.MongoClients;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;

abstract class ReminderTestSupport extends com.festiva.i18n.MessagesTestSupport {
    com.mongodb.client.MongoClient client;
    MongoTemplate mongo;
    ReminderJournal journal;
    FriendService friends;
    UserPreferenceService prefs;
    NotificationSender sender;
    BirthdayReminder reminder;
    SimpleMeterRegistry meters;
    final LocalDate date = LocalDate.of(2026, 12, 11);

    @AfterEach void close() { client.close(); }

    @BeforeEach void setup() {
        client = MongoClients.create(MongoFixture.MONGO.getReplicaSetUrl());
        mongo = new MongoTemplate(client, getClass().getSimpleName());
        mongo.getDb().drop();
        journal = new ReminderJournal(mongo);
        friends = mock(FriendService.class); prefs = mock(UserPreferenceService.class); sender = mock(NotificationSender.class);
        meters = new SimpleMeterRegistry(); new TelegramPollingMetrics(meters);
        reminder = new BirthdayReminder(friends, sender, prefs, new ReminderMetrics(meters), journal);
        when(friends.getAllUserIds()).thenReturn(List.of(1L));
        when(prefs.findByUserIds(List.of(1L))).thenReturn(Map.of());
    }
    Friend friend(String id) {
        Friend f = new Friend("Private synthetic name", date.minusYears(20)); f.setId(id); return f;
    }
    void scan() { reminder.checkBirthdaysForHour(date.atTime(9, 0).atZone(ZoneOffset.UTC), "scheduled"); }
    Map<String,Object> evidence() { return new BotEvidenceEndpoint(mongo, meters).evidence(); }

}
