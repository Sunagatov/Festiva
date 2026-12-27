package com.festiva.friend.api;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("FriendService")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class FriendServiceTest {

    @Mock
    FriendMongoRepository friendRepository;

    @InjectMocks
    FriendService friendService;

    @Test
    @DisplayName("addFriend when cap reached → throws and does not save")
    void addFriend_whenCapReached_throws() {
        when(friendRepository.countByTelegramUserId(1L)).thenReturn((long) FriendService.FRIEND_CAP);

        assertThatThrownBy(() -> friendService.addFriend(1L, new Friend("Alice", LocalDate.of(1990, 3, 15))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Friend cap");

        verify(friendRepository, never()).insert(any(Friend.class));
    }

    @Test
    void uncertainInsertReservesTheLastSlotAndItsNameWithoutRetrying() {
        var existing = Collections.nCopies(FriendService.FRIEND_CAP - 1, new Friend("Existing", null, 1, 1));
        when(friendRepository.findByTelegramUserId(1L)).thenReturn(existing);
        when(friendRepository.insert(any(Friend.class))).thenThrow(new QueryTimeoutException("timeout"));

        var result = friendService.importFriends(1L, List.of(new Friend("One", null, 1, 2),
                new Friend("ONE", null, 1, 3), new Friend("Two", null, 1, 4)));

        assertThat(result.saved()).isZero();
        assertThat(result.duplicates()).containsExactly("ONE");
        assertThat(result.unconfirmed()).isOne();
        assertThat(result.overCapacity()).isOne();
        verify(friendRepository).insert(any(Friend.class));
    }

    @Test
    void malformedStoredRowDoesNotSuppressTheNextValidBirthday() {
        var malformed = new Friend("Invalid", null, 2, 29);
        malformed.setBirthYear(2025);
        var valid = new Friend("Valid", null, 2, 29);
        var result = friendService.importFriends(1L, List.of(malformed, valid));
        assertThat(result.invalid()).isOne();
        assertThat(result.saved()).isOne();
        verify(friendRepository).insert(valid);
        verify(friendRepository, never()).insert(malformed);
    }
}
