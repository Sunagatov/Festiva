package com.festiva.state;

import com.festiva.friend.workflow.FriendWorkflowSessionRepository;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.importing.PendingIcsImportRepository;
import com.festiva.importing.PendingIcsImportService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("UserStateService")
@SuppressWarnings("unused")
class UserStateServiceTest {

    FriendWorkflowSessionRepository friendWorkflowSessionRepository;
    PendingIcsImportRepository pendingIcsImportRepository;
    UserSessionRepository userSessionRepository;
    UserStateService service;

    @BeforeEach
    void setUp() {
        friendWorkflowSessionRepository = mock(FriendWorkflowSessionRepository.class);
        pendingIcsImportRepository = mock(PendingIcsImportRepository.class);
        userSessionRepository = mock(UserSessionRepository.class);
        service = new UserStateService(
            userSessionRepository,
            new FriendWorkflowSessionService(friendWorkflowSessionRepository),
            new PendingIcsImportService(pendingIcsImportRepository)
        );
    }

    @Test
    @DisplayName("new user defaults to IDLE state")
    void newUser_defaultsToIdle() {
        assertThat(service.getState(1L)).isEqualTo(BotState.IDLE);
    }

    @Test
    @DisplayName("setState() / getState() round-trips correctly")
    void setState_roundTrips() {
        service.setState(1L, BotState.WAITING_FOR_ADD_FRIEND_NAME);
        assertThat(service.getState(1L)).isEqualTo(BotState.WAITING_FOR_ADD_FRIEND_NAME);
    }

    @Test
    @DisplayName("clearState() resets to IDLE and clears friend workflow state")
    void clearState_resetsToIdle() {
        service.setState(1L, BotState.WAITING_FOR_ADD_FRIEND_DATE);
        service.getState(1L);
        service.clearState(1L);
        assertThat(service.getState(1L)).isEqualTo(BotState.IDLE);
        verify(friendWorkflowSessionRepository).save(any(com.festiva.friend.workflow.FriendWorkflowSession.class));
        verify(friendWorkflowSessionRepository, never()).deleteById(1L);
        verify(pendingIcsImportRepository).deleteByUserId(1L);
    }

    @Test
    @DisplayName("sessions are isolated per userId")
    void sessions_areIsolatedPerUser() {
        service.setState(1L, BotState.WAITING_FOR_ADD_FRIEND_NAME);
        assertThat(service.getState(2L)).isEqualTo(BotState.IDLE);
    }

    @Test
    @DisplayName("persisted sessions older than one hour expire")
    void persistedStaleSession_expires() {
        UserSession stale = new UserSession();
        stale.setUserId(9L);
        stale.setState(BotState.WAITING_FOR_ICS_CONFIRM);
        stale.setLastActivity(LocalDateTime.now().minusHours(2));
        when(userSessionRepository.findById(9L)).thenReturn(Optional.of(stale));

        assertThat(service.getState(9L)).isEqualTo(BotState.IDLE);
    }

    @Test
    void expiredOrRestoredRemovalPromptsCannotAuthorizeDeletion() {
        var session = new UserSession();
        session.setUserId(11L);
        session.touch();
        when(userSessionRepository.findById(11L)).thenReturn(Optional.of(session));
        String token = service.beginRemoval(11L, "friend");
        session.setLastActivity(LocalDateTime.now().minusHours(1));
        assertThat(service.consumeRemoval(11L, "friend", token)).isFalse();

        var restored = new UserSession();
        restored.touch();
        restored.setState(BotState.WAITING_FOR_REMOVE_CONFIRM);
        when(userSessionRepository.findById(12L)).thenReturn(Optional.of(restored));
        assertThat(service.getState(12L)).isEqualTo(BotState.IDLE);
        assertThat(service.consumeRemoval(12L, "friend", token)).isFalse();
    }

    @Test
    void failedSaveDoesNotLeaveAnActivePromptInMemory() {
        when(userSessionRepository.save(any())).thenThrow(new IllegalStateException());
        assertThatThrownBy(() -> service.beginEvent(1L, "custom"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.getState(1L)).isEqualTo(BotState.IDLE);
        assertThat(service.pendingEvent(1L)).isNull();
    }

    @Test void failedDraftCleanupCannotLeaveACachedResetThatNeverReachedStorage() {
        service.setState(1L, BotState.WAITING_FOR_ICS_CONFIRM);
        var persisted = new UserSession();
        persisted.touch();
        persisted.setState(BotState.WAITING_FOR_ICS_CONFIRM);
        when(userSessionRepository.findById(1L)).thenReturn(Optional.of(persisted));
        org.mockito.Mockito.doThrow(new IllegalStateException("unavailable")).when(pendingIcsImportRepository).deleteByUserId(1L);
        assertThatThrownBy(() -> service.clearState(1L)).isInstanceOf(IllegalStateException.class);
        assertThat(service.getState(1L)).isEqualTo(BotState.WAITING_FOR_ICS_CONFIRM);
    }

    @Test void interruptedRemovalCannotReuseTheSameConfirmation() {
        var token = service.beginRemoval(1L, "friend");
        org.mockito.Mockito.doThrow(new IllegalStateException("unavailable")).doNothing()
                .when(pendingIcsImportRepository).deleteByUserId(1L);
        assertThatThrownBy(() -> service.consumeRemoval(1L, "friend", token)).isInstanceOf(IllegalStateException.class);
        assertThat(service.consumeRemoval(1L, "friend", token)).isFalse();
    }

    @Test
    void readsDoNotGrantAnotherHourOrKeepAnExpiredPromptAlive() {
        var restored = new UserSession();
        var lastWrite = LocalDateTime.now().minusMinutes(58);
        restored.setUserId(7L);
        restored.setLastActivity(lastWrite);
        restored.setState(BotState.WAITING_FOR_EVENT);
        restored.setPendingEvent("custom");
        when(userSessionRepository.findById(7L)).thenReturn(Optional.of(restored));

        assertThat(service.getState(7L)).isEqualTo(BotState.WAITING_FOR_EVENT);
        assertThat(restored.getLastActivity()).isEqualTo(lastWrite);
        restored.setLastActivity(LocalDateTime.now().minusHours(1));
        assertThat(service.getState(7L)).isEqualTo(BotState.IDLE);
        assertThat(service.pendingEvent(7L)).isNull();
    }

    @Test
    void invalidStoredTimesCannotResumeAnEdit() {
        for (long user : new long[]{1L, 2L}) {
            var session = new UserSession();
            session.setState(BotState.WAITING_FOR_EDIT_DATE);
            if (user == 2L) session.setLastActivity(LocalDateTime.now().plusMinutes(5));
            when(userSessionRepository.findById(user)).thenReturn(Optional.of(session));
            assertThat(service.getState(user)).isEqualTo(BotState.IDLE);
        }
    }
}
