package com.festiva.friend.api;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.DatePickerCallbackHandler;
import com.festiva.friend.handler.EditCallbackHandler;
import com.festiva.friend.handler.ListCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("FriendCallbackService")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class FriendCallbackServiceTest extends MessagesTestSupport {

    @Mock private FriendService friendService;
    @Mock private UserStateService userStateService;
    @Mock private DatePickerCallbackHandler datePickerHandler;
    @Mock private EditCallbackHandler editHandler;
    @Mock private UserDateService userDateService;
    @Mock private ListCommandHandler listHandler;
    @InjectMocks private FriendCallbackService service;

    @BeforeEach
    void defaults() {
        lenient().when(userDateService.todayFor(anyLong())).thenReturn(LocalDate.now());
    }

    @Test
    @DisplayName("REMOVE_ callback stores pending friend and returns confirmation")
    void removeCallback_storesPendingAndReturnsConfirmation() {
        Friend alice = new Friend("Alice", LocalDate.of(1990, 1, 1));
        alice.setId("id-alice");
        when(friendService.findOwnedFriend("id-alice", 1L)).thenReturn(Optional.of(alice));

        CallbackResult result = service.handle("REMOVE_id-alice", 1L, Lang.EN);

        verify(userStateService).beginRemoval(1L, "CONFIRM_REMOVE_id-alice");
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.CONFIRM_REMOVE_ASK, "Alice"));
        assertThat(result.markup).isNotNull();
    }

    @Test
    @DisplayName("CONFIRM_REMOVE_ callback deletes friend and clears state")
    void confirmRemoveCallback_deletesFriendAndClearsState() {
        Friend alice = new Friend("Alice", LocalDate.of(1990, 1, 1));
        alice.setId("id-alice");
        when(friendService.deleteFriendById("id-alice", 1L)).thenReturn(Optional.of(alice));

        when(userStateService.consumeRemoval(1L, "CONFIRM_REMOVE_id-alice", "example")).thenReturn(true);
        CallbackResult result = service.handle("CONFIRM_REMOVE_id-alice:example", 1L, Lang.EN);

        verify(friendService).deleteFriendById("id-alice", 1L);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.FRIEND_REMOVED, "Alice"));
    }

    @Test
    void confirmationCannotReportSuccessWhenTheOwnedTargetDisappeared() {
        when(userStateService.consumeRemoval(1L, "CONFIRM_REMOVE_id-alice", "example")).thenReturn(true);
        when(friendService.deleteFriendById("id-alice", 1L)).thenReturn(Optional.empty());
        var result = service.handle("CONFIRM_REMOVE_id-alice:example", 1L, Lang.RU);
        assertThat(result.text).isEqualTo(Messages.get(Lang.RU, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("MONTH_ callback filters friends by month")
    void monthCallback_filtersFriendsByMonth() {
        Friend june = new Friend("Alice", LocalDate.of(1990, 6, 15));
        Friend december = new Friend("Bob", LocalDate.of(1990, 12, 1));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(june, december));
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2024, 6, 1));

        CallbackResult result = service.handle("MONTH_6", 1L, Lang.EN);

        assertThat(result.text).contains("Alice").doesNotContain("Bob");
        assertThat(result.markup).isNotNull();
        assertThat(result.markup.getKeyboard().getFirst().getFirst().getCallbackData())
                .isEqualTo(com.festiva.command.handler.MoreCommandHandler.CALLBACK_BROWSE);
    }

    @Test
    @DisplayName("MONTH_CURRENT callback resolves current month and returns no-birthdays message")
    void monthCurrentCallback_returnsNoBirthdaysMessage() {
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of());
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2024, 3, 15));

        CallbackResult result = service.handle("MONTH_CURRENT", 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.BIRTHDAYS_NONE,
                Month.MARCH.getDisplayName(TextStyle.FULL_STANDALONE, Lang.EN.locale())));
        assertThat(result.markup).isNotNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void editAndRemoveKeepTheirOwnActionsWhenPagingAndClamping(Lang lang) {
        var friends = java.util.stream.IntStream.range(0, 11).mapToObj(i -> {
            var friend = new Friend("Fixture", null, 2, 29, com.festiva.friend.entity.Relationship.PET);
            friend.setId("item" + i);
            return friend;
        }).toList();
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(friends);
        for (String prefix : List.of("EDIT_", "REMOVE_")) {
            var first = service.handle(prefix + "PAGE_0", 1L, lang).markup.getKeyboard();
            assertThat(first.get(10).getFirst().getCallbackData()).isEqualTo(prefix + "PAGE_1");
            var last = service.handle(prefix + "PAGE_99", 1L, lang).markup.getKeyboard();
            assertThat(last).hasSize(3);
            assertThat(last.getFirst().getFirst().getText()).isEqualTo("Fixture 🐾 — 29.02");
            assertThat(last.getFirst().getFirst().getCallbackData()).isEqualTo(prefix + "item10");
            assertThat(last.get(1).getFirst().getCallbackData()).isEqualTo(prefix + "PAGE_0");
        }
        verifyNoInteractions(userStateService, editHandler);
    }

    @Test
    void malformedPickerPagesCannotFallThroughToAContactAction() {
        for (String data : List.of("EDIT_PAGE_", "REMOVE_PAGE_-1", "EDIT_PAGE_+2", "REMOVE_PAGE_x_1", "EDIT_PAGE_9999999999")) {
            assertThat(service.handle(data, 1L, Lang.EN).text).isEqualTo(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
        }
        verifyNoInteractions(friendService, userStateService, editHandler);
    }
}
