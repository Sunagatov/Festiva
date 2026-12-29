package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.function.Function;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@DisplayName("DatePickerCallbackHandler")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class DatePickerCallbackHandlerTest extends MessagesTestSupport {

    @Mock FriendService friendService;
    @Mock UserStateService userStateService;
    @Mock FriendWorkflowSessionService friendWorkflowSessionService;
    @Mock UserDateService userDateService;
    @InjectMocks DatePickerCallbackHandler handler;

    @BeforeEach
    void setup() {
        lenient().when(friendService.updateFriendRelationshipById(anyString(), anyLong(), any(), any())).thenReturn(true);
        lenient().when(friendWorkflowSessionService.getPendingName(anyLong())).thenReturn("Alice");
        lenient().when(friendWorkflowSessionService.getPendingYear(anyLong())).thenReturn(1990);
        lenient().when(friendWorkflowSessionService.getPendingDay(anyLong())).thenReturn(15);
        lenient().when(friendWorkflowSessionService.getPendingMonth(anyLong())).thenReturn(3);
        lenient().when(friendWorkflowSessionService.getYearPageOffset(anyLong())).thenReturn(DatePickerKeyboard.initialOffset(java.time.LocalDate.now().getYear()));
        lenient().when(userDateService.todayFor(anyLong())).thenReturn(LocalDate.now());
    }

    @Test
    @DisplayName("handleYearPage with null pendingName → SESSION_EXPIRED")
    void handleYearPage_nullName_returnsSessionExpired() {
        when(friendWorkflowSessionService.getPendingName(1L)).thenReturn(null);

        CallbackResult result = handler.handleYearPage(DatePickerKeyboard.DATE_YEAR_PAGE_PREFIX + "0", 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleYearPick with null pendingName → SESSION_EXPIRED")
    void handleYearPick_nullName_returnsSessionExpired() {
        when(friendWorkflowSessionService.getPendingName(1L)).thenReturn(null);

        CallbackResult result = handler.handleYearPick(DatePickerKeyboard.DATE_YEAR_PREFIX + "1990", 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleMonthPick with null pendingName → SESSION_EXPIRED")
    void handleMonthPick_nullName_returnsSessionExpired() {
        when(friendWorkflowSessionService.getPendingName(1L)).thenReturn(null);

        CallbackResult result = handler.handleMonthPick(DatePickerKeyboard.DATE_MONTH_PREFIX + "3", 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleDayPick future date → error text AND keyboard returned")
    void handleDayPick_futureDate_returnsErrorWithKeyboard() {
        LocalDate future = LocalDate.now().plusYears(1);
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(future.getYear());
        when(friendWorkflowSessionService.getPendingMonth(1L)).thenReturn(future.getMonthValue());

        CallbackResult result = handler.handleDayPick(
                DatePickerKeyboard.DATE_DAY_PREFIX + future.getDayOfMonth(), 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.DATE_FUTURE_ERROR));
        assertThat(result.markup).isNotNull();
        verify(userDateService).todayFor(1L);
    }

    @Test
    @DisplayName("handleRelationship at cap → clears state and returns cap message")
    void handleRelationship_atCap_clearsStateAndReturnsCap() {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(
                java.util.Collections.nCopies(FriendService.FRIEND_CAP, null));

        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "FRIEND", 1L, Lang.EN);

        verify(userStateService).clearState(1L);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.FRIEND_CAP, FriendService.FRIEND_CAP));
    }

    @Test
    @DisplayName("handleYearPick prompt contains /cancel hint")
    void handleYearPick_prompt_containsCancelHint() {
        CallbackResult result = handler.handleYearPick(DatePickerKeyboard.DATE_YEAR_PREFIX + "1990", 1L, Lang.EN);

        assertThat(result.text).contains("/cancel");
        assertThat(result.text).contains("📅 1990 → __");
    }

    @Test
    @DisplayName("handleSkipYear prompt stays on month picker without breadcrumb")
    void handleSkipYear_prompt_hasNoBreadcrumb() {
        CallbackResult result = handler.handleSkipYear(1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.DATE_PICK_MONTH, "Alice"));
        assertThat(result.text).doesNotContain("📅");
    }

    @Test
    @DisplayName("handleMonthPick with year → day prompt shows month and year breadcrumb")
    void handleMonthPick_withYear_showsMonthYearBreadcrumb() {
        CallbackResult result = handler.handleMonthPick(DatePickerKeyboard.DATE_MONTH_PREFIX + "3", 1L, Lang.EN);

        assertThat(result.text).contains("📅 March 1990 → __");
    }

    @Test
    @DisplayName("handleMonthPick without year → day prompt shows month breadcrumb")
    void handleMonthPick_withoutYear_showsMonthBreadcrumb() {
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(null);

        CallbackResult result = handler.handleMonthPick(DatePickerKeyboard.DATE_MONTH_PREFIX + "3", 1L, Lang.EN);

        assertThat(result.text).contains("📅 March → __");
        assertThat(result.text).doesNotContain("1990");
    }

    @Test
    @DisplayName("handleRelationship with year → returns preview card")
    void handleRelationship_withYear_returnsPreviewCard() {
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(1990);
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(List.of());

        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "FRIEND", 1L, Lang.EN);

        assertThat(result.text).isEqualTo("""
                ✅ Added!
                👤 Alice
                📅 March 15, 1990
                💞 Friend""");
    }

    @Test
    @DisplayName("handleRelationship without year → omits year in preview card")
    void handleRelationship_withoutYear_omitsYearInPreviewCard() {
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(null);
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(List.of());

        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "SKIP", 1L, Lang.EN);

        assertThat(result.text).isEqualTo("""
                ✅ Added!
                👤 Alice
                📅 March 15""");
    }

    @Test
    @DisplayName("handleRelationship RU → returns localized preview card")
    void handleRelationship_ru_returnsLocalizedPreviewCard() {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(List.of());

        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "FRIEND", 1L, Lang.RU);

        assertThat(result.text).isEqualTo("""
                ✅ Добавлено!
                👤 Alice
                📅 15 марта 1990
                💞 Друг""");
    }

    @Test
    @DisplayName("handleDayPick add flow → relationship prompt contains /cancel hint")
    void handleDayPick_addFlow_relationshipPromptContainsCancelHint() {
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_ADD_FRIEND_DATE);

        CallbackResult result = handler.handleDayPick(DatePickerKeyboard.DATE_DAY_PREFIX + "15", 1L, Lang.EN);

        assertThat(result.text).contains("/cancel");
    }

    @Test
    @DisplayName("handleDayPick add flow success → friend_added message contains next-step hint")
    void handleRelationship_success_containsNextStepHint() {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(List.of());

        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "SKIP", 1L, Lang.EN);

        assertThat(result.markup).isNotNull();
    }

    @Test
    @DisplayName("handleDayPick in add flow → transitions to relationship picker")
    void handleDayPick_addFlow_showsRelationshipPicker() {
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_ADD_FRIEND_DATE);

        CallbackResult result = handler.handleDayPick(DatePickerKeyboard.DATE_DAY_PREFIX + "15", 1L, Lang.EN);

        verify(userStateService).setState(1L, BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.RELATIONSHIP_PICK, "Alice\n🎂 March 15, 1990"));
        assertThat(result.markup).isNotNull();
    }

    @Test
    @DisplayName("handleBackToMonth → month prompt keeps selected year breadcrumb")
    void handleBackToMonth_keepsYearBreadcrumb() {
        CallbackResult result = handler.handleBackToMonth(1L, Lang.EN);

        assertThat(result.text).contains("📅 1990 → __");
    }

    @Test
    @DisplayName("handleDayPick in edit flow → updates date and clears state")
    void handleDayPick_editFlow_updatesDate() {
        when(friendService.updateFriendDateById("id-alice", 1L, 1990, 3, 15)).thenReturn(true);
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_EDIT_DATE);
        when(friendWorkflowSessionService.getPendingId(1L)).thenReturn("id-alice");

        CallbackResult result = handler.handleDayPick(DatePickerKeyboard.DATE_DAY_PREFIX + "15", 1L, Lang.EN);

        verify(friendService).updateFriendDateById(eq("id-alice"), eq(1L), eq(1990), eq(3), eq(15));
        verify(userStateService).clearState(1L);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.EDIT_DATE_DONE, "Alice"));
    }

    @Test
    @DisplayName("handleDayPick with future date → returns date-future error")
    void handleDayPick_futureDate_returnsError() {
        LocalDate future = LocalDate.now().plusYears(1);
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(future.getYear());
        when(friendWorkflowSessionService.getPendingMonth(1L)).thenReturn(future.getMonthValue());

        CallbackResult result = handler.handleDayPick(
                DatePickerKeyboard.DATE_DAY_PREFIX + future.getDayOfMonth(), 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.DATE_FUTURE_ERROR));
    }

    @Test
    @DisplayName("handleDayPick future date uses user-local today")
    void handleDayPick_futureDate_usesUserLocalToday() {
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2024, 3, 15));
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(2024);
        when(friendWorkflowSessionService.getPendingMonth(1L)).thenReturn(3);

        CallbackResult result = handler.handleDayPick(DatePickerKeyboard.DATE_DAY_PREFIX + "16", 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.DATE_FUTURE_ERROR));
        verify(userDateService).todayFor(1L);
    }

    @Test
    @DisplayName("handleDayPick with null session state → returns SESSION_EXPIRED")
    void handleDayPick_nullSession_returnsSessionExpired() {
        when(friendWorkflowSessionService.getPendingYear(1L)).thenReturn(null);
        when(friendWorkflowSessionService.getPendingMonth(1L)).thenReturn(null);

        CallbackResult result = handler.handleDayPick(DatePickerKeyboard.DATE_DAY_PREFIX + "15", 1L, Lang.EN);

        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
    }

    @Test
    @DisplayName("handleRelationship → adds friend with relationship and clears state")
    void handleRelationship_addsFriendWithRelationship() {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(List.of());

        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "FRIEND", 1L, Lang.EN);

        verify(friendService).addBirthday(eq(1L), argThat(f ->
                "Alice".equals(f.getName()) && f.getRelationship() == Relationship.FRIEND));
        verify(userStateService).clearState(1L);
        assertThat(result.text).isEqualTo("""
                ✅ Added!
                👤 Alice
                📅 March 15, 1990
                💞 Friend""");
    }

    @Test
    @DisplayName("handleRelationship with SKIP → adds friend with null relationship")
    void handleRelationship_skip_addsWithNullRelationship() {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendService.getFriends(1L)).thenReturn(List.of());

        handler.handleRelationship(DatePickerCallbackHandler.RELATIONSHIP_PREFIX + "SKIP", 1L, Lang.EN);

        verify(friendService).addBirthday(eq(1L), argThat(f -> f.getRelationship() == null));
    }

    @Test
    @DisplayName("handleEditRelationship with pendingId → looks up by ID and updates")
    void handleEditRelationship_withPendingId_updatesByFriend() {
        Friend alice = new Friend("Alice", LocalDate.of(1990, 3, 15));
        alice.setId("id-alice");
        lenient().when(friendWorkflowSessionService.getPendingId(1L)).thenReturn("id-alice");
        lenient().when(friendService.findOwnedFriend("id-alice", 1L)).thenReturn(Optional.of(alice));

        CallbackResult result = handler.handleEditRelationship(
                DatePickerCallbackHandler.EDIT_REL_PREFIX + "FRIEND", 1L, Lang.EN);

        verify(friendService).updateFriendRelationshipById("id-alice", 1L, Relationship.FRIEND, null);
        verify(userStateService).clearState(1L);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.EDIT_REL_DONE, "Alice"));
    }

    @Test
    @DisplayName("handleEditRelationship with SKIP → sets relationship to null")
    void handleEditRelationship_skip_setsNull() {
        Friend alice = new Friend("Alice", LocalDate.of(1990, 3, 15));
        alice.setId("id-alice");
        lenient().when(friendWorkflowSessionService.getPendingId(1L)).thenReturn("id-alice");
        lenient().when(friendService.findOwnedFriend("id-alice", 1L)).thenReturn(Optional.of(alice));

        handler.handleEditRelationship(DatePickerCallbackHandler.EDIT_REL_PREFIX + "SKIP", 1L, Lang.EN);

        verify(friendService).updateFriendRelationshipById("id-alice", 1L, null, null);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void expandedAddAndEditPickersExposeEveryRelationshipWithValidCallbacks(Lang lang) {
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_ADD_FRIEND_DATE);
        CallbackResult addPicker = handler.handleDayPick(DatePickerKeyboard.DATE_DAY_PREFIX + "15", 1L, lang);
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP);
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        assertRelationshipButtons(addPicker, lang, DatePickerCallbackHandler.RELATIONSHIP_PREFIX,
                data -> handler.handleRelationship(data, 1L, lang));

        Friend friend = new Friend("Alice", LocalDate.of(1990, 3, 15));
        when(friendService.findOwnedFriend("id-alice", 1L)).thenReturn(Optional.of(friend));
        CallbackResult editPicker = handler.handleEditFieldRel(EditCallbackHandler.EDIT_FIELD_REL + "id-alice", 1L, lang);
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_EDIT_RELATIONSHIP);
        when(friendWorkflowSessionService.getPendingId(1L)).thenReturn("id-alice");
        assertRelationshipButtons(editPicker, lang, DatePickerCallbackHandler.EDIT_REL_PREFIX,
                data -> handler.handleEditRelationship(data, 1L, lang));
        verify(friendService).findOwnedFriend("id-alice", 1L);
        verifyNoMoreInteractions(friendService);
        verify(userStateService, never()).clearState(anyLong());
    }

    private void assertRelationshipButtons(CallbackResult home, Lang lang, String prefix,
                                           Function<String, CallbackResult> tap) {
        var roots = checkedButtons(home, prefix);
        assertThat(home.markup.getKeyboard()).extracting(List::size).containsExactly(2, 2, 2, 2, 2, 1);
        assertThat(roots).extracting(InlineKeyboardButton::getText).containsExactlyElementsOf(lang == Lang.EN
                ? List.of("❤️ Couple", "👨‍👩‍👧 Family", "🌳 Relatives", "👫 Friends", "💼 Work",
                        "🎓 Study & sport", "🐾 Pet", "👤 Other", "✏️ Custom", "⏭ Skip")
                : List.of("❤️ Пара", "👨‍👩‍👧 Семья", "🌳 Родственники", "👫 Друзья", "💼 Работа",
                        "🎓 Учёба и спорт", "🐾 Питомец", "👤 Другое", "✏️ Своё", "⏭ Пропустить"));
        assertThat(roots.getLast().getCallbackData()).isEqualTo(prefix + "SKIP");
        var choices = new ArrayList<>(roots.subList(6, 8));
        for (var category : roots.subList(0, 6)) {
            var current = tap.apply(category.getCallbackData());
            int pages = switch (category.getCallbackData().substring(prefix.length())) {
                case "NAV:RELATIVES:1" -> 6;
                case "NAV:FAMILY:1" -> 2;
                default -> 1;
            };
            CallbackResult previous = null;
            for (int page = 1; page <= pages; page++) {
                assertThat(current.text).startsWith(category.getText()).contains("Alice", "/cancel");
                if (pages > 1) assertThat(current.text).contains(page + " / " + pages);
                var buttons = checkedButtons(current, prefix);
                var leaves = buttons.stream().filter(b -> !b.getCallbackData().startsWith(prefix + "NAV:")).toList();
                assertThat(leaves).hasSizeBetween(1, 8);
                choices.addAll(leaves);
                if (category.getCallbackData().equals(prefix + "NAV:FRIENDS:1")) {
                    var sections = buttons.stream().filter(b -> b.getCallbackData().startsWith(prefix + "NAV:FRIENDS:")).toList();
                    assertThat(sections).hasSize(4);
                    for (var section : sections) {
                        var child = tap.apply(section.getCallbackData());
                        assertThat(child.text).startsWith(section.getText());
                        var childButtons = checkedButtons(child, prefix);
                        choices.addAll(childButtons.stream().filter(b -> !b.getCallbackData().startsWith(prefix + "NAV:")).toList());
                        assertThat(tap.apply(childButtons.get(childButtons.size() - 2).getCallbackData()).markup).isEqualTo(current.markup);
                        assertThat(tap.apply(childButtons.getLast().getCallbackData()).markup).isEqualTo(home.markup);
                    }
                }
                assertThat(buttons.getLast().getText()).isEqualTo(lang == Lang.EN
                        ? "← Back to categories" : "← Назад к категориям");
                var back = tap.apply(buttons.getLast().getCallbackData());
                assertThat(back.markup).isEqualTo(home.markup);
                assertThat(back.text).isEqualTo(home.text);
                var prev = buttons.stream().filter(b -> b.getText().equals("◀️")).findFirst();
                var next = buttons.stream().filter(b -> b.getText().equals("▶️")).findFirst();
                assertThat(prev.isPresent()).isEqualTo(page > 1);
                assertThat(next.isPresent()).isEqualTo(page < pages);
                if (previous != null) {
                    assertThat(tap.apply(prev.orElseThrow().getCallbackData()).markup).isEqualTo(previous.markup);
                }
                previous = current;
                if (page < pages) current = tap.apply(next.orElseThrow().getCallbackData());
            }
        }
        assertThat(choices).hasSize(Relationship.values().length);
        for (Relationship relationship : Relationship.values()) {
            assertThat(choices).anySatisfy(button -> {
                assertThat(button.getText()).isEqualTo(relationship.label(lang));
                assertThat(button.getCallbackData()).isEqualTo(prefix + relationship.name());
            });
        }
    }

    private List<InlineKeyboardButton> checkedButtons(CallbackResult result, String prefix) {
        var rows = result.markup.getKeyboard();
        assertThat(rows).hasSizeLessThanOrEqualTo(10);
        for (var row : rows) {
            assertThat(row).hasSizeBetween(1, 2);
            for (var button : row) {
                var data = button.getCallbackData();
                if (data.equals("ADD_DATE_BACK") || data.equals("EDIT_id-alice")) continue;
                assertThat(data).startsWith(prefix);
                assertThat(data.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isBetween(1, 64);
                String text = button.getText();
                if (!data.startsWith(prefix + "NAV:") && text.codePointCount(0, text.length()) > 12) {
                    assertThat(row).hasSize(1);
                }
            }
        }
        return rows.stream().flatMap(List::stream).filter(b -> b.getCallbackData().startsWith(prefix)).toList();
    }

    @Test
    void invalidOrExpiredNavigationDoesNotSaveOrClearEitherForm() {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendWorkflowSessionService.getPendingId(1L)).thenReturn("id-alice");
        when(userStateService.getState(1L)).thenReturn(BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP);
        String expired = Messages.get(Lang.EN, Messages.SESSION_EXPIRED);
        for (String route : List.of("", "FRIENDS:6", "FAMILY:3", "UNKNOWN:1", "RELATIVES:0", "RELATIVES:7", "HOME:1")) {
            assertThat(handler.handleRelationship("RELATIONSHIP_NAV:" + route, 1L, Lang.EN).text).isEqualTo(expired);
        }
        assertThat(handler.handleEditRelationship("EDIT_REL_NAV:HOME", 1L, Lang.EN).text).isEqualTo(expired);
        when(userStateService.getState(1L)).thenReturn(BotState.IDLE);
        assertThat(handler.handleRelationship("RELATIONSHIP_NAV:HOME", 1L, Lang.EN).text).isEqualTo(expired);
        verifyNoInteractions(friendService);
        verify(userStateService, never()).clearState(anyLong());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void allRelationshipCallbacksSaveAndEditTheSelectedValueInEitherLanguage(Lang lang) {
        when(friendWorkflowSessionService.getPendingDay(1L)).thenReturn(15);
        when(friendWorkflowSessionService.getPendingId(1L)).thenReturn("id-alice");
        when(friendService.getFriends(1L)).thenReturn(List.of());
        for (Relationship relationship : Relationship.values()) {
            CallbackResult added = handler.handleRelationship(
                    DatePickerCallbackHandler.RELATIONSHIP_PREFIX + relationship.name(), 1L, lang);
            verify(friendService).addBirthday(eq(1L), argThat(friend -> friend.getRelationship() == relationship));
            String label = relationship.label(lang);
            assertThat(added.text).contains(label.substring(label.indexOf(' ') + 1));

            handler.handleEditRelationship(DatePickerCallbackHandler.EDIT_REL_PREFIX + relationship.name(), 1L, lang);
            verify(friendService).updateFriendRelationshipById("id-alice", 1L, relationship, null);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"EX_PARTNER", "MUTUAL_FRIEND", "CRUSH"})
    void excludedCallbacksDoNotCreateAFriend(String value) {
        CallbackResult result = handler.handleRelationship(
                DatePickerCallbackHandler.RELATIONSHIP_PREFIX + value, 1L, Lang.RU);
        assertThat(result.text).isEqualTo(Messages.get(Lang.RU, Messages.SESSION_EXPIRED));
        verifyNoInteractions(friendService);
    }

}
