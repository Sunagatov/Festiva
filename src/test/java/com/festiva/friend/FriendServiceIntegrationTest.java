package com.festiva.friend;

import com.festiva.IntegrationTestBase;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("FriendService (integration)")
@SuppressWarnings("unused")
class FriendServiceIntegrationTest extends IntegrationTestBase {

    @Autowired FriendService friendService;
    @Autowired FriendMongoRepository repo;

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
    void deleteOwnedFriend() {
        friendService.addFriend(1L, new Friend("Alice", LocalDate.of(1990, 1, 1)));
        String id = friendService.getFriends(1L).getFirst().getId();
        friendService.deleteFriendById(id, 2L);
        assertThat(friendService.getFriends(1L)).hasSize(1);
        friendService.deleteFriendById(id, 1L);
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
}
