package com.festiva.notification;

import com.festiva.IntegrationTestBase;
import com.festiva.bot.BirthdayBot;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.i18n.Lang;
import com.festiva.user.UserPreference;
import com.festiva.user.UserPreferenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("BirthdayReminder (integration)")
@SuppressWarnings("unused")
class BirthdayReminderTest extends IntegrationTestBase {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    private static final ZonedDateTime NOTIFY_TIME = TODAY.atTime(9, 0).atZone(ZoneOffset.UTC);

    @Autowired BirthdayReminder birthdayReminder;
    @Autowired FriendService friendService;
    @Autowired FriendMongoRepository friendMongoRepository;
    @Autowired UserPreferenceRepository userPreferenceRepository;
    @Autowired BirthdayBot birthdayBot;

    @BeforeEach
    void clean() {
        friendMongoRepository.deleteAll();
        userPreferenceRepository.deleteAll();
        org.mockito.Mockito.lenient().when(birthdayBot.send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
    }

    private void savePrefs(long userId) {
        userPreferenceRepository.save(new UserPreference(userId, Lang.EN, 9, "UTC", null));
    }

    @Test
    @DisplayName("birthday today → notification contains friend's name")
    void todayBirthday_sendsNotificationWithName() {
        savePrefs(10L);
        friendService.addFriend(10L, new Friend("Alice", TODAY.minusYears(30)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot).send(eq(10L), contains("Alice"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("birthday tomorrow → notification contains friend's name")
    void tomorrowBirthday_sendsNotificationWithName() {
        savePrefs(11L);
        friendService.addFriend(11L, new Friend("Bob", TODAY.plusDays(1).minusYears(25)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot).send(eq(11L), contains("Bob"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("birthday in 7 days → notification contains friend's name")
    void weekBirthday_sendsNotificationWithName() {
        savePrefs(12L);
        friendService.addFriend(12L, new Friend("Carol", TODAY.plusDays(7).minusYears(20)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot).send(eq(12L), contains("Carol"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("birthday in 10 days → no notification sent")
    void irrelevantDate_noNotification() {
        savePrefs(13L);
        friendService.addFriend(13L, new Friend("Dave", TODAY.plusDays(10).minusYears(20)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot, never()).send(anyLong(), anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("notification failure → does not propagate exception")
    void notificationFailure_doesNotPropagateException() {
        savePrefs(14L);
        friendService.addFriend(14L, new Friend("FailFriend", TODAY.minusYears(25)));
        when(birthdayBot.send(eq(14L), anyString(), org.mockito.ArgumentMatchers.any())).thenThrow(new RuntimeException("send failed"));
        assertThatCode(() -> birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("wrong notify hour → no notification sent")
    void wrongHour_noNotification() {
        userPreferenceRepository.save(new UserPreference(15L, Lang.EN, 10, "UTC", null));
        friendService.addFriend(15L, new Friend("Eve", TODAY.minusYears(30)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot, never()).send(eq(15L), anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("notify disabled for friend → no notification sent")
    void notifyDisabled_noNotification() {
        savePrefs(17L);
        Friend f = new Friend("Grace", TODAY.minusYears(30));
        f.setNotifyEnabled(false);
        friendService.addFriend(17L, f);
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot, never()).send(eq(17L), anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("already notified today → no duplicate notification")
    void alreadyNotifiedToday_noDuplicate() {
        UserPreference pref = new UserPreference(18L, Lang.EN, 9, "UTC", TODAY);
        userPreferenceRepository.save(pref);
        friendService.addFriend(18L, new Friend("Hank", TODAY.minusYears(30)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot, never()).send(eq(18L), anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("birthday today RU → notification in Russian")
    void todayBirthday_ru_sendsRuNotification() {
        userPreferenceRepository.save(new UserPreference(19L, Lang.RU, 9, "UTC", null));
        friendService.addFriend(19L, new Friend("Ivan", TODAY.minusYears(30)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot).send(eq(19L), contains("Ivan"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("uncertain send → day not marked, no blind resend")
    void uncertainSend_dayNotMarked_noBlindResend() {
        savePrefs(21L);
        friendService.addFriend(21L, new Friend("RetryFriend", TODAY.minusYears(30)));
        when(birthdayBot.send(eq(21L), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(false);

        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);

        UserPreference pref = userPreferenceRepository.findById(21L).orElseThrow();
        assertThat(pref.getLastNotifiedDate())
                .as("lastNotifiedDate must NOT be set when all sends failed")
                .isNull();

        // An uncertain result cannot be retried, including after a restart.
        org.mockito.Mockito.reset(birthdayBot);
        when(birthdayBot.send(eq(21L), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot, never()).send(eq(21L), anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("partial failure → each occurrence attempted once, day not complete")
    void partialSendFailure_onceAndNotMarkedComplete() {
        savePrefs(31L);
        friendService.addFriend(31L, new Friend("SentFriend", TODAY.minusYears(30)));
        friendService.addFriend(31L, new Friend("FailedFriend", TODAY.minusYears(28)));
        when(birthdayBot.send(eq(31L), contains("SentFriend"), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        when(birthdayBot.send(eq(31L), contains("FailedFriend"), org.mockito.ArgumentMatchers.any())).thenReturn(false);

        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);

        UserPreference pref = userPreferenceRepository.findById(31L).orElseThrow();
        assertThat(pref.getLastNotifiedDate()).isNull();
        verify(birthdayBot, org.mockito.Mockito.times(1)).send(eq(31L), contains("FailedFriend"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("birthday today → notification contains age")
    void todayBirthday_notificationContainsAge() {
        savePrefs(20L);
        friendService.addFriend(20L, new Friend("Judy", TODAY.minusYears(30)));
        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);
        verify(birthdayBot).send(eq(20L), contains("30"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("send returns false → lastNotifiedDate is not persisted")
    void sendReturnsFalse_lastNotifiedDateNotPersisted() {
        savePrefs(30L);
        friendService.addFriend(30L, new Friend("FalseReturn", TODAY.minusYears(20)));
        when(birthdayBot.send(eq(30L), anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(false);

        birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME);

        UserPreference pref = userPreferenceRepository.findById(30L).orElseThrow();
        assertThat(pref.getLastNotifiedDate()).isNull();
    }

    @Test
    @DisplayName("invalid timezone in prefs → skips user, no exception")
    void invalidTimezone_skipsUserSilently() {
        userPreferenceRepository.save(new UserPreference(16L, Lang.EN, 9, "Not/AZone", null));
        friendService.addFriend(16L, new Friend("Frank", TODAY.minusYears(30)));
        assertThatCode(() -> birthdayReminder.checkBirthdaysForHour(NOTIFY_TIME)).doesNotThrowAnyException();
        verify(birthdayBot, never()).send(eq(16L), anyString(), org.mockito.ArgumentMatchers.any());
    }
}
