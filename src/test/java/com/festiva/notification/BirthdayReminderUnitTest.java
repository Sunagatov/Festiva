package com.festiva.notification;

import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.user.UserPreference;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;

@DisplayName("BirthdayReminder unit behaviour")
@ExtendWith(MockitoExtension.class)
class BirthdayReminderUnitTest extends MessagesTestSupport {

    @Mock FriendService friendService;
    @Mock NotificationSender notificationSender;
    @Mock UserPreferenceService userPreferenceService;
    @Mock ReminderMetrics reminderMetrics;
    @Mock ReminderJournal journal;

    @InjectMocks BirthdayReminder reminder;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(journal.decision(any(), anyLong(), any(), any(), any(), any(), any()))
                .thenAnswer(call -> new ReminderJournal.Decision(call.getArgument(6), call.getArgument(5), false));
        org.mockito.Mockito.lenient().when(journal.claim(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"UTC", "Asia/Kolkata", "Asia/Kathmandu"})
    void additionalScheduledTicksDoNotSendAfterTheSelectedLocalMinute(String timezone) {
        var today = LocalDate.of(2026, 12, 10);
        var users = List.of(1L);
        when(friendService.getAllUserIds()).thenReturn(users);
        when(userPreferenceService.findByUserIds(users))
                .thenReturn(Map.of(1L, new UserPreference(1L, Lang.EN, 9, timezone, null)));
        when(friendService.getFriendsByUserIds(users))
                .thenReturn(Map.of(1L, List.of(friend("Synthetic reminder", today.minusYears(25)))));

        for (int minute : new int[]{15, 30, 45}) {
            reminder.checkBirthdaysForHour(today.atTime(9, minute).atZone(ZoneId.of(timezone))
                    .withZoneSameInstant(ZoneId.of("UTC")), "scheduled");
        }

        verify(notificationSender, never()).send(eq(1L), anyString(), org.mockito.ArgumentMatchers.any());
        verify(userPreferenceService, never()).markLastNotifiedDate(1L, today);
    }

    @Test
    void startupCatchUpStillWorksWithinTheSelectedLocalHour() {
        var today = LocalDate.of(2026, 12, 10);
        var users = List.of(1L);
        when(friendService.getAllUserIds()).thenReturn(users);
        when(userPreferenceService.findByUserIds(users)).thenReturn(Map.of());
        when(friendService.getFriendsByUserIds(users))
                .thenReturn(Map.of(1L, List.of(friend("Startup reminder", today.minusYears(25)))));
        when(notificationSender.send(eq(1L), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);

        reminder.checkBirthdaysForHour(today.atTime(9, 30).atZone(ZoneId.of("UTC")), "startup");

        verify(notificationSender).send(eq(1L), contains("Startup reminder"), org.mockito.ArgumentMatchers.any());
        verify(userPreferenceService).markLastNotifiedDate(1L, today);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "UTC", "Asia/Kolkata", "Asia/Kathmandu", "Australia/Darwin", "America/St_Johns", "Pacific/Chatham"
    })
    void scheduledTickAtTheSelectedLocalTimeSendsAndMarksThatLocalDate(String timezone) {
        var today = LocalDate.of(2026, 12, 10);
        var users = List.of(1L);
        when(friendService.getAllUserIds()).thenReturn(users);
        when(userPreferenceService.findByUserIds(users))
                .thenReturn(Map.of(1L, new UserPreference(1L, Lang.EN, 9, timezone, null)));
        when(friendService.getFriendsByUserIds(users))
                .thenReturn(Map.of(1L, List.of(friend("Local reminder", today.minusYears(25)))));
        when(notificationSender.send(eq(1L), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);

        reminder.checkBirthdaysForHour(today.atTime(9, 0).atZone(ZoneId.of(timezone))
                .withZoneSameInstant(ZoneId.of("UTC")), "scheduled");

        verify(notificationSender).send(eq(1L), contains("Local reminder"), org.mockito.ArgumentMatchers.any());
        verify(userPreferenceService).markLastNotifiedDate(1L, today);
    }

    @Test
    @DisplayName("known-year Feb 29 birthday is reminded on Feb 28 in a non-leap year")
    void leapDayBirthday_nonLeapYear_sendsOnFebruary28() {
        long userId = 1L;
        LocalDate observedBirthday = LocalDate.of(2025, 2, 28);
        ZonedDateTime utcNow = observedBirthday.atTime(9, 0).atZone(ZoneId.of("UTC"));
        UserPreference preference = new UserPreference(userId, Lang.EN, 9, "UTC", null);
        Friend leapDayFriend = friend("Leap", LocalDate.of(2000, 2, 29));

        when(friendService.getAllUserIds()).thenReturn(List.of(userId));
        when(userPreferenceService.findByUserIds(List.of(userId))).thenReturn(Map.of(userId, preference));
        when(friendService.getFriendsByUserIds(List.of(userId))).thenReturn(Map.of(userId, List.of(leapDayFriend)));
        when(notificationSender.send(org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);

        reminder.checkBirthdaysForHour(utcNow);

        verify(notificationSender).send(org.mockito.ArgumentMatchers.eq(userId), contains("Leap"), org.mockito.ArgumentMatchers.any());
        verify(userPreferenceService).markLastNotifiedDate(userId, observedBirthday);
    }

    @Test
    void blockedRecipientIsSkippedWithoutRetryingOrMarkingAsNotified() {
        long blockedUser = 1L;
        when(journal.start(eq("manual"), org.mockito.ArgumentMatchers.any())).thenReturn("scan");
        when(journal.suppressAfterBlock("scan", blockedUser)).thenReturn(1);
        long otherUser = 2L;
        LocalDate today = LocalDate.of(2026, 11, 28);
        ZonedDateTime utcNow = today.atTime(9, 0).atZone(ZoneId.of("UTC"));
        List<Long> users = List.of(blockedUser, otherUser);
        Friend first = friend("First", today.minusYears(25));
        Friend second = friend("Second", today.minusYears(25));
        when(friendService.getAllUserIds()).thenReturn(users);
        when(userPreferenceService.findByUserIds(users)).thenReturn(Map.of());
        when(friendService.getFriendsByUserIds(users))
                .thenReturn(Map.of(blockedUser, List.of(first, second), otherUser, List.of(second)));
        when(notificationSender.send(eq(blockedUser), anyString(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new NotificationSender.RecipientUnavailableException());
        when(notificationSender.send(eq(otherUser), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);

        reminder.checkBirthdaysForHour(utcNow);

        verify(notificationSender).send(eq(blockedUser), anyString(), org.mockito.ArgumentMatchers.any());
        verify(userPreferenceService, never()).markLastNotifiedDate(blockedUser, today);
        verify(userPreferenceService).markLastNotifiedDate(otherUser, today);
        verify(reminderMetrics).recordUnavailableRecipient();
        verify(reminderMetrics).complete(null, true, 1, 0);
    }

    @Test
    void oneUsersPreferenceWriteFailureDoesNotSuppressOtherUsersReminders() {
        LocalDate today = LocalDate.of(2026, 12, 9);
        List<Long> users = List.of(1L, 2L);
        Friend friend = friend("Reminder", today.minusYears(25));
        when(friendService.getAllUserIds()).thenReturn(users);
        when(userPreferenceService.findByUserIds(users)).thenReturn(Map.of());
        when(friendService.getFriendsByUserIds(users)).thenReturn(Map.of(1L, List.of(friend), 2L, List.of(friend)));
        when(notificationSender.send(org.mockito.ArgumentMatchers.anyLong(), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        doThrow(new IllegalStateException("Synthetic persistence failure"))
                .when(userPreferenceService).markLastNotifiedDate(1L, today);

        assertDoesNotThrow(() -> reminder.checkBirthdaysForHour(today.atTime(9, 0).atZone(ZoneId.of("UTC"))));

        verify(notificationSender).send(eq(2L), contains("Reminder"), org.mockito.ArgumentMatchers.any());
        verify(userPreferenceService).markLastNotifiedDate(2L, today);
        verify(reminderMetrics).complete(null, false, 2, 0);
    }
    private Friend friend(String name, LocalDate date) {
        Friend f = new Friend(name, date); f.setId(name); return f;
    }
}
