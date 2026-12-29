package com.festiva.friend.workflow;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FriendWorkflowSessionServiceTest {

    @Test
    void persistedSessionOlderThanOneHourExpires() {
        FriendWorkflowSessionRepository repository = mock(FriendWorkflowSessionRepository.class);
        FriendWorkflowSession stale = new FriendWorkflowSession();
        stale.setUserId(7L);
        stale.setPendingName("Old name");
        stale.setLastActivity(LocalDateTime.now().minusHours(2));
        when(repository.findById(7L)).thenReturn(Optional.of(stale));

        FriendWorkflowSessionService service = new FriendWorkflowSessionService(repository);

        assertThat(service.getPendingName(7L)).isNull();
    }

    @Test
    void aFailedDraftWriteReloadsThePersistedSessionInsteadOfServingLocalEdits() {
        var repository = mock(FriendWorkflowSessionRepository.class);
        when(repository.save(any())).thenThrow(new IllegalStateException());
        var service = new FriendWorkflowSessionService(repository);
        assertThatThrownBy(() -> service.setPendingName(1L, "Fixture"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.getPendingName(1L)).isNull();
    }

    @Test
    void clearingAWorkflowNeedsNoPriorReadAndLeavesAnEmptySession() {
        var repository = mock(FriendWorkflowSessionRepository.class);
        var service = new FriendWorkflowSessionService(repository);
        service.clear(1L);
        assertThat(service.getPendingId(1L)).isNull();
        verify(repository, never()).findById(1L);
        verify(repository).save(argThat(
                session -> session.getUserId() == 1L && session.getLastActivity() != null));
    }

    @Test
    void readingCachedWorkflowCannotExtendTheLifetimeOfTheTarget() {
        var repository = mock(FriendWorkflowSessionRepository.class);
        var restored = new FriendWorkflowSession();
        var lastWrite = LocalDateTime.now().minusMinutes(59);
        restored.setUserId(7L);
        restored.setLastActivity(lastWrite);
        restored.setPendingId("fixture");
        when(repository.findById(7L)).thenReturn(Optional.of(restored));
        var service = new FriendWorkflowSessionService(repository);

        assertThat(service.getPendingId(7L)).isEqualTo("fixture");
        assertThat(restored.getLastActivity()).isEqualTo(lastWrite);
        restored.setLastActivity(LocalDateTime.now().minusHours(1));
        assertThat(service.getPendingId(7L)).isNull();
        service.setPendingName(7L, "New");
        assertThat(service.getPendingId(7L)).isNull();
        assertThat(service.getPendingName(7L)).isEqualTo("New");
    }
}
