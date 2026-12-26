package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("EditCallbackHandler")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class EditCallbackHandlerTest extends MessagesTestSupport {

    @Mock com.festiva.user.api.UserDateService dates;
    @Mock FriendService friendService;
    @Mock UserStateService userStateService;
    @Mock FriendWorkflowSessionService friendWorkflowSessionService;
    @InjectMocks EditCallbackHandler handler;

    @BeforeEach
    void setup() {
        lenient().when(dates.todayFor(anyLong())).thenReturn(java.time.LocalDate.now());
        Friend alice = new Friend("Alice", LocalDate.of(1990, 3, 15));
        alice.setId("id-alice");
        lenient().when(friendService.findOwnedFriend("id-alice", 1L)).thenReturn(Optional.of(alice));
    }

    @Test
    @DisplayName("handleEditSelect → response contains friend name and field buttons use ID")
    void handleEditSelect_containsNameAndIdButtons() {
        CallbackResult result = handler.handleEditSelect(EditCallbackHandler.EDIT_PREFIX + "id-alice", 1L, Lang.EN);

        assertThat(result.text).contains("Alice");
        assertThat(result.markup).isNotNull();
        result.markup.getKeyboard().stream().flatMap(Collection::stream)
                .filter(btn -> !com.festiva.command.handler.MoreCommandHandler.CALLBACK_BACK.equals(btn.getCallbackData()))
                .forEach(btn -> assertThat(btn.getCallbackData()).contains("id-alice"));
    }

    @Test
    @DisplayName("handleEditSelect → friend not found returns SESSION_EXPIRED")
    void handleEditSelect_notFound_returnsSessionExpired() {
        when(friendService.findOwnedFriend("ghost", 1L)).thenReturn(Optional.empty());
        CallbackResult result = handler.handleEditSelect(EditCallbackHandler.EDIT_PREFIX + "ghost", 1L, Lang.EN);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleEditFieldName → stores pendingName and pendingId, sets state")
    void handleEditFieldName_storesPendingAndSetsState() {
        handler.handleEditFieldName(EditCallbackHandler.EDIT_FIELD_NAME + "id-alice", 1L, Lang.EN);

        verify(friendWorkflowSessionService).setPendingName(1L, "Alice");
        verify(friendWorkflowSessionService).setPendingId(1L, "id-alice");
        verify(userStateService).setState(1L, BotState.WAITING_FOR_EDIT_NAME);
    }

    @Test
    @DisplayName("handleEditFieldName → friend not found returns SESSION_EXPIRED")
    void handleEditFieldName_notFound_returnsSessionExpired() {
        when(friendService.findOwnedFriend("ghost", 1L)).thenReturn(Optional.empty());
        CallbackResult result = handler.handleEditFieldName(EditCallbackHandler.EDIT_FIELD_NAME + "ghost", 1L, Lang.EN);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleEditFieldDate → stores pendingName and pendingId, sets WAITING_FOR_EDIT_DATE")
    void handleEditFieldDate_storesPendingAndSetsState() {
        handler.handleEditFieldDate(EditCallbackHandler.EDIT_FIELD_DATE + "id-alice", 1L, Lang.EN);

        verify(friendWorkflowSessionService).setPendingName(1L, "Alice");
        verify(friendWorkflowSessionService).setPendingId(1L, "id-alice");
        verify(friendWorkflowSessionService).setYearPageOffset(1L, DatePickerKeyboard.initialOffset(java.time.LocalDate.now().getYear()));
        verify(userStateService).setState(1L, BotState.WAITING_FOR_EDIT_DATE);
    }

    @Test
    @DisplayName("handleEditNotify → sets the requested state and returns confirmation")
    void handleEditNotify_setsAndReturnsMessage() {
        when(friendService.setNotifications("id-alice", 1L, true))
                .thenReturn(Optional.of(new Friend("Alice", LocalDate.of(1990, 3, 15))));

        CallbackResult result = handler.handleEditNotify(EditCallbackHandler.notificationAction("id-alice", true), 1L, Lang.EN);

        verify(friendService).setNotifications("id-alice", 1L, true);
        assertThat(result.text).contains("Alice");
    }

    @Test
    @DisplayName("handleEditNotify → friend not found returns SESSION_EXPIRED")
    void handleEditNotify_notFound_returnsSessionExpired() {
        when(friendService.setNotifications("ghost", 1L, true)).thenReturn(Optional.empty());
        CallbackResult result = handler.handleEditNotify(EditCallbackHandler.notificationAction("ghost", true), 1L, Lang.EN);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleEditSelect prompt shows current-value summary")
    void handleEditSelect_prompt_showsCurrentValueSummary() {
        CallbackResult result = handler.handleEditSelect(EditCallbackHandler.EDIT_PREFIX + "id-alice", 1L, Lang.EN);
        assertThat(result.text).contains("What would you like to change?", "👤 Alice", "📅 15.03.1990", "Reminders: <b>ON");
        assertThat(result.text).contains("Current:");
    }

    @Test
    @DisplayName("handleEditNotify success returns quick action buttons")
    void handleEditNotify_success_returnsQuickActions() {
        when(friendService.setNotifications("id-alice", 1L, true))
                .thenReturn(Optional.of(new Friend("Alice", LocalDate.of(1990, 3, 15))));
        CallbackResult result = handler.handleEditNotify(EditCallbackHandler.notificationAction("id-alice", true), 1L, Lang.EN);
        assertThat(result.text).doesNotContain("/edit");
        assertThat(result.markup).isNotNull();
    }

    @Test
    @DisplayName("handleEditNotify RU → returns RU message")
    void handleEditNotify_ru_returnsRuMessage() {
        when(friendService.setNotifications("id-alice", 1L, false))
                .thenReturn(Optional.of(new Friend("Alice", LocalDate.of(1990, 3, 15))));
        CallbackResult result = handler.handleEditNotify(EditCallbackHandler.notificationAction("id-alice", false), 1L, Lang.RU);
        assertThat(result.text).contains(Messages.get(Lang.RU, Messages.EDIT_NOTIFY_TOGGLED, "Alice",
                Messages.get(Lang.RU, Messages.NOTIFY_STATUS_OFF)));
    }

    @Test
    void oldToggleWithoutAnExplicitStateExpiresWithoutChangingPreferences() {
        var result = handler.handleEditNotify(EditCallbackHandler.EDIT_FIELD_NOTIFY + "id-alice", 1L, Lang.EN);
        assertThat(result.text).isEqualTo(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
        verifyNoInteractions(friendService);
    }
}
