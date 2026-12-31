package com.festiva.friend;

import com.festiva.IntegrationTestBase;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.bson.Document;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("FriendService (integration)")
@SuppressWarnings("unused")
class FriendServiceIntegrationTest extends IntegrationTestBase {

    @Autowired FriendService friendService;
    @Autowired FriendMongoRepository repo;
    @Autowired MongoTemplate mongo;

    @BeforeEach
    void clean() { repo.deleteAll(); }

    @Test
    @DisplayName("addFriend() persists and getFriends() retrieves it")
    void addAndRetrieve() {
        friendService.addFriend(1L, new Friend("Alice", LocalDate.of(1990, 6, 15)));
        assertThat(friendService.getFriends(1L))
                .hasSize(1)
                .first().extracting(Friend::getName).isEqualTo("Alice");
    }

    @Test
    @DisplayName("friendExists() returns true only for the saved friend")
    void friendExists() {
        friendService.addFriend(1L, new Friend("Alice", LocalDate.of(1990, 1, 1)));
        assertThat(friendService.friendExists(1L, "Alice")).isTrue();
        assertThat(friendService.friendExists(1L, "Bob")).isFalse();
    }

    @Test
    @DisplayName("Removal requires the matching owner and friend id")
    void deleteOwnedFriend() throws Exception {
        friendService.addFriend(1L, new Friend("Alice", LocalDate.of(1990, 1, 1)));
        String id = friendService.getFriends(1L).getFirst().getId();
        assertThat(friendService.deleteFriendById(id, 2L)).isEmpty();
        assertThat(friendService.getFriends(1L)).hasSize(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> friendService.deleteFriendById(id, 1L));
            var second = executor.submit(() -> friendService.deleteFriendById(id, 1L));
            var removed = java.util.stream.Stream.concat(first.get().stream(), second.get().stream());
            assertThat(removed).extracting(Friend::getId).containsExactly(id);
        }
        assertThat(friendService.getFriends(1L)).isEmpty();
    }

    @Test
    @DisplayName("friends are isolated per telegramUserId")
    void userIsolation() {
        friendService.addFriend(1L, new Friend("Alice", LocalDate.of(1990, 1, 1)));
        friendService.addFriend(2L, new Friend("Bob",   LocalDate.of(1990, 1, 1)));
        assertThat(friendService.getFriends(1L)).extracting(Friend::getName).containsExactly("Alice");
        assertThat(friendService.getFriends(2L)).extracting(Friend::getName).containsExactly("Bob");
    }

    @Test
    @DisplayName("getFriendsByUserIds() returns friends grouped by userId")
    void getFriendsByUserIds() {
        friendService.addFriend(10L, new Friend("A", LocalDate.of(1990, 1, 1)));
        friendService.addFriend(10L, new Friend("B", LocalDate.of(1991, 2, 2)));
        friendService.addFriend(20L, new Friend("C", LocalDate.of(1992, 3, 3)));

        var result = friendService.getFriendsByUserIds(List.of(10L, 20L));

        assertThat(result.get(10L)).extracting(Friend::getName).containsExactlyInAnyOrder("A", "B");
        assertThat(result.get(20L)).extracting(Friend::getName).containsExactly("C");
    }

    @Test
    @DisplayName("getAllUserIds() returns distinct user IDs that have friends")
    void getAllUserIds() {
        friendService.addFriend(10L, new Friend("A", LocalDate.of(1990, 1, 1)));
        friendService.addFriend(20L, new Friend("B", LocalDate.of(1990, 1, 1)));
        assertThat(friendService.getAllUserIds()).containsExactlyInAnyOrder(10L, 20L);
    }

    @Test
    void importRechecksNamesakesAndCountsEveryBirthdayAgainstTheCap() {
        var existing = IntStream.range(0, FriendService.FRIEND_CAP - 2)
                .mapToObj(i -> new Friend("Fixture " + i, null, 1, 1)).toList();
        existing.forEach(f -> f.setTelegramUserId(1L));
        repo.insert(existing);
        friendService.addBirthday(1L, new Friend("Fixture 0", 1992, 3, 1));
        friendService.addFriend(2L, new Friend("Other", null, 2, 29));
        var result = friendService.importFriends(1L, List.of(new Friend(" FIXTURE 0 ", 1994, 2, 2),
                new Friend("Other", null, 2, 29), new Friend("Extra", 2000, 3, 1)));
        assertThat(result.saved()).isOne();
        assertThat(result.duplicates()).containsExactly("FIXTURE 0");
        assertThat(result.overCapacity()).isOne();
        assertThat(friendService.getFriends(1L)).hasSize(FriendService.FRIEND_CAP).anyMatch(f -> !f.hasYear() && f.getBirthDay() == 29);
        assertThat(friendService.getFriends(2L)).hasSize(1);
    }

    @Test
    void editingOneFieldPreservesDataWrittenByOtherVersions() {
        var friend = new Friend("Fixture", null, 2, 29);
        friendService.addFriend(1L, friend);
        var raw = mongo.getCollection(mongo.getCollectionName(Friend.class));
        var owner = new Document("telegramUserId", 1L);
        raw.updateOne(owner, new Document("$set", new Document("extraField", "retained")));

        String id = friend.getId();
        friendService.updateNote(1L, id, "Example");
        friendService.updateFriendNameById(id, 1L, "Renamed");
        friendService.updateFriendDateById(id, 1L, 2000, 2, 29);
        friendService.updateUsername(1L, id, "fixture_user");
        friendService.updateIntervals(1L, id, 1);
        friendService.setNotifications(id, 1L, false);
        friendService.updateFriendRelationshipById(id, 1L, null, "Example label");

        assertThat(raw.find(owner).first()).containsEntry("extraField", "retained")
                .containsEntry("name", "Renamed").containsEntry("normalizedName", "renamed")
                .containsEntry("birthYear", 2000).containsEntry("note", "Example")
                .containsEntry("telegramUsername", "fixture_user").containsEntry("reminderMask", 1)
                .containsEntry("notifyEnabled", false).containsEntry("customRelationship", "Example label");
    }

    @Test
    void editsCannotCrossOwnersOrRecreateADeletedFriend() {
        var friend = new Friend("Fixture", 2000, 2, 29);
        friendService.addFriend(1L, friend);
        String id = friend.getId();

        assertThat(friendService.updateNote(2L, id, "Hidden")).isEmpty();
        assertThat(friendService.updateUsername(2L, id, "fixture_user")).isEmpty();
        assertThat(friendService.updateIntervals(2L, id, 1)).isEmpty();
        assertThat(friendService.setNotifications(id, 2L, false)).isEmpty();
        assertThat(friendService.updateFriendDateById(id, 2L, null, 1, 2)).isFalse();
        assertThat(friendService.updateFriendNameById(id, 2L, "Changed")).isFalse();
        assertThat(friendService.updateFriendRelationshipById(id, 2L, null, "Changed")).isFalse();
        assertThat(repo.findById(id)).contains(friend);

        friendService.deleteFriendById(id, 1L);
        assertThat(friendService.updateNote(1L, id, "Late")).isEmpty();
        assertThat(repo.findById(id)).isEmpty();
    }

    @Test
    void repeatedEditsCanClearOptionalValuesWithoutChangingAnotherNamesake() {
        var original = new Friend("Fixture", 1990, 1, 1);
        var second = new Friend("Fixture", 2000, 2, 29);
        friendService.addBirthday(1L, original);
        friendService.addBirthday(1L, second);
        String id = second.getId();
        friendService.updateNote(1L, id, "Temporary");
        friendService.updateIntervals(1L, id, 1);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(friendService.updateFriendDateById(id, 1L, null, 2, 29)).isTrue();
            assertThat(friendService.updateNote(1L, id, null)).isPresent();
            assertThat(friendService.updateIntervals(1L, id, null)).isPresent();
        }

        var saved = repo.findById(id).orElseThrow();
        assertThat(saved.getBirthYear()).isNull();
        assertThat(saved.getReminderMask()).isNull();
        assertThat(saved.getNote()).isNull();
        assertThat(saved.getNormalizedName()).isNotEqualTo(original.getNormalizedName());
        assertThat(repo.findById(original.getId())).contains(original);
    }
}
