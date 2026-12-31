package com.festiva.user.api;

import com.festiva.IntegrationTestBase;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.i18n.Lang;
import com.festiva.user.UserPreference;
import com.festiva.user.UserPreferenceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class UserPreferenceServiceIntegrationTest extends IntegrationTestBase {
    @Autowired UserPreferenceService service;
    @Autowired UserPreferenceRepository repository;
    @Autowired FriendMongoRepository friends;

    @BeforeEach @AfterEach void clean() {
        repository.deleteAll();
        friends.deleteAll();
    }

    private void legacyOwner(long user) {
        var contact = new Friend("Fixture", null, 12, 10);
        contact.setTelegramUserId(user);
        friends.insert(contact);
    }

    @Test void everyFirstWriteUpsertsTheRequestedValueAndDefaults() {
        var date = LocalDate.of(2026, 12, 10);
        service.setLanguage(1L, Lang.RU);
        service.setNotifyHour(2L, 18);
        service.setTimezone(3L, "Europe/London");
        legacyOwner(4L);
        service.markLastNotifiedDate(4L, date);
        assertThat(repository.findById(1L)).get().extracting(UserPreference::getLang,
                UserPreference::getNotifyHour, UserPreference::getTimezone).containsExactly(Lang.RU, 9, "UTC");
        assertThat(repository.findById(2L)).get().extracting(UserPreference::getLang,
                UserPreference::getNotifyHour, UserPreference::getTimezone).containsExactly(Lang.EN, 18, "UTC");
        assertThat(repository.findById(3L)).get().extracting(UserPreference::getLang,
                UserPreference::getNotifyHour, UserPreference::getTimezone).containsExactly(Lang.EN, 9, "Europe/London");
        assertThat(repository.findById(4L)).get().extracting(UserPreference::getLang,
                UserPreference::getNotifyHour, UserPreference::getTimezone, UserPreference::getLastNotifiedDate)
                .containsExactly(Lang.EN, 9, "UTC", date);
        assertThat(repository.count()).isEqualTo(4);
    }

    @Test void concurrentFirstSettingsAndReminderWritesRetainEveryField() throws Exception {
        var date = LocalDate.of(2026, 12, 10);
        for (long id = 100; id < 120; id++) {
            long userId = id;
            legacyOwner(userId);
            var start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(4)) {
                var language = pool.submit(() -> { await(start); service.setLanguage(userId, Lang.RU); });
                var hour = pool.submit(() -> { await(start); service.setNotifyHour(userId, 18); });
                var zone = pool.submit(() -> { await(start); service.setTimezone(userId, "Europe/London"); });
                var marker = pool.submit(() -> { await(start); service.markLastNotifiedDate(userId, date); });
                start.countDown();
                language.get(10, TimeUnit.SECONDS); hour.get(10, TimeUnit.SECONDS);
                zone.get(10, TimeUnit.SECONDS); marker.get(10, TimeUnit.SECONDS);
            }
            assertThat(repository.findById(userId)).get().extracting(UserPreference::getLang,
                    UserPreference::getNotifyHour, UserPreference::getTimezone, UserPreference::getLastNotifiedDate)
                    .containsExactly(Lang.RU, 18, "Europe/London", date);
        }
        assertThat(repository.count()).isEqualTo(20);
    }

    private static void await(CountDownLatch start) {
        try { start.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }
}
