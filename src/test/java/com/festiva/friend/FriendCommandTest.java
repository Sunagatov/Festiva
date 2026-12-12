package com.festiva.friend;

import com.festiva.IntegrationTestBase;
import com.festiva.bot.CallbackQueryHandler;
import com.festiva.command.CommandRouter;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.handler.DatePickerKeyboard;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.handler.EditCallbackHandler;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.UserSessionRepository;
import com.festiva.state.UserStateService;
import com.festiva.user.UserPreferenceRepository;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Friend commands (integration)")
@SuppressWarnings("unused")
class FriendCommandTest extends IntegrationTestBase {

    private static final Lang L = Lang.RU;

    @Autowired CommandRouter commandRouter;
    @Autowired CallbackQueryHandler callbackQueryHandler;
    @Autowired FriendService friendService;
    @Autowired FriendMongoRepository friendMongoRepository;
    @Autowired UserStateService userStateService;
    @Autowired UserSessionRepository userSessionRepository;
    @Autowired UserPreferenceRepository userPreferenceRepository;
    @Autowired UserPreferenceService userPreferenceService;

    @BeforeEach
    void clean() {
        friendMongoRepository.deleteAll();
        userSessionRepository.deleteAll();
        userPreferenceRepository.deleteAll();
    }

    @Test
    @DisplayName("/add → name → year/month/day callbacks → persists friend and confirms")
    void addFriend_persistsAndConfirms() {
        userPreferenceService.setLanguage(1L, L);

        commandRouter.route(update(1L, "/add"));
        commandRouter.route(update(1L, "Alice"));
        callbackQueryHandler.handle(callback(1L, DatePickerKeyboard.DATE_YEAR_PREFIX + "1990"));
        callbackQueryHandler.handle(callback(1L, DatePickerKeyboard.DATE_MONTH_PREFIX + "6"));
        callbackQueryHandler.handle(callback(1L, DatePickerKeyboard.DATE_DAY_PREFIX + "15"));
        EditMessageText result = callbackQueryHandler.handle(callback(1L, "RELATIONSHIP_FRIEND"));

        Friend saved = friendService.getFriends(1L).getFirst();
        assertThat(saved.getName()).isEqualTo("Alice");
        assertThat(saved.getBirthDate()).isEqualTo(LocalDate.of(1990, 6, 15));
        assertThat(result.getText()).isEqualTo("""
                ✅ Добавлено!
                👤 Alice
                📅 15 июня 1990
                💞 Друг""");
    }

    @Test
    void navigateAddAndEditInPlaceWithoutSavingIntermediateSteps() {
        long user = 78L;
        userPreferenceService.setLanguage(user, L);
        commandRouter.route(update(user, "/add"));
        commandRouter.route(update(user, "Alex"));
        callbackQueryHandler.handle(callback(user, DatePickerKeyboard.DATE_SKIP_YEAR));
        callbackQueryHandler.handle(callback(user, DatePickerKeyboard.DATE_MONTH_PREFIX + "2"));
        var home = callbackQueryHandler.handle(callback(user, DatePickerKeyboard.DATE_DAY_PREFIX + "29"));
        var relatives = tap(user, home, "🌳 Родственники");
        var second = tap(user, relatives, "▶️");
        var back = tap(user, second, "← Назад к категориям");
        var friends = tap(user, back, "👫 Друзья");
        assertThat(friendService.getFriends(user)).isEmpty();
        tap(user, friends, "🧸 Друг / подруга детства");
        Friend saved = friendService.getFriends(user).getFirst();
        assertThat(saved.getRelationship()).isEqualTo(Relationship.CHILDHOOD_FRIEND);
        assertThat(saved.hasYear()).isFalse();
        assertThat(saved.getBirthMonthDay()).isEqualTo(java.time.MonthDay.of(2, 29));

        var edit = callbackQueryHandler.handle(callback(user, EditCallbackHandler.EDIT_FIELD_REL + saved.getId()));
        var last = tap(user, tap(user, tap(user, edit, "🌳 Родственники"), "▶️"), "▶️");
        assertThat(friendService.getFriends(user).getFirst().getRelationship()).isEqualTo(Relationship.CHILDHOOD_FRIEND);
        tap(user, last, "👨 Отчим");
        assertThat(friendService.getFriends(user)).singleElement().satisfies(friend -> {
            assertThat(friend.getId()).isEqualTo(saved.getId());
            assertThat(friend.getRelationship()).isEqualTo(Relationship.STEPDAD);
        });
    }

    private EditMessageText tap(long user, EditMessageText message, String label) {
        var button = message.getReplyMarkup().getKeyboard().stream().flatMap(java.util.List::stream)
                .filter(b -> b.getText().equals(label)).findFirst().orElseThrow();
        var result = callbackQueryHandler.handle(callback(user, button.getCallbackData()));
        assertThat(result.getMessageId()).isEqualTo(message.getMessageId());
        return result;
    }

    @Test
    @DisplayName("/add duplicate name → returns name-exists error containing the name")
    void addDuplicateFriend_returnsError() {
        userPreferenceService.setLanguage(2L, L);
        friendService.addFriend(2L, new Friend("Bob", LocalDate.of(1985, 3, 20)));

        commandRouter.route(update(2L, "/add"));
        var result = commandRouter.route(update(2L, "Bob"));

        assertThat(result.getText()).contains(Messages.get(L, Messages.NAME_EXISTS, "Bob"));
    }

    @Test
    @DisplayName("/remove existing friend → confirms removal, list is empty")
    void removeFriend_confirmsAndListIsEmpty() {
        userPreferenceService.setLanguage(3L, L);
        friendService.addFriend(3L, new Friend("Carol", LocalDate.of(2000, 1, 1)));
        String friendId = friendService.getFriends(3L).getFirst().getId();

        commandRouter.route(update(3L, "/remove"));
        callbackQueryHandler.handle(callback(3L, "REMOVE_" + friendId));
        callbackQueryHandler.handle(callback(3L, "CONFIRM_REMOVE_" + friendId));

        assertThat(friendService.getFriends(3L)).isEmpty();
    }

    @Test
    @DisplayName("/cancel during /add flow → confirms cancel, no friend saved")
    void cancelDuringAdd_clearsState() {
        userPreferenceService.setLanguage(6L, L);

        commandRouter.route(update(6L, "/add"));
        var result = commandRouter.route(update(6L, "/cancel"));

        assertThat(result.getText()).contains(Messages.get(L, Messages.CANCEL_ACTIVE));
        assertThat(friendService.getFriends(6L)).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void realCommandsAndCallbacksKeepCalendarAndStatsScopedToViewer(Lang lang) {
        long owner = 190L;
        long other = 191L;
        for (long user : new long[]{owner, other}) {
            userPreferenceService.setLanguage(user, lang);
            userPreferenceService.setTimezone(user, "Pacific/Kiritimati");
        }
        boolean ru = lang == Lang.RU;
        var today = LocalDate.now(java.time.ZoneId.of("Pacific/Kiritimati"));
        friendService.addFriend(owner, new Friend("Owner", today.minusYears(25), Relationship.DAD));
        friendService.addFriend(other, new Friend("Visitor", today.minusYears(35), Relationship.DAD));
        var calendar = commandRouter.route(update(owner, "/calendar"));
        assertThat(calendar.getText()).contains("Owner").doesNotContain("Visitor");
        var keyboard = (InlineKeyboardMarkup) calendar.getReplyMarkup();
        var date = keyboard.getKeyboard().stream().flatMap(java.util.List::stream)
                .filter(b -> b.getText().equals(today.getDayOfMonth() + "•")).findFirst().orElseThrow();
        var day = callbackQueryHandler.handle(callback(owner, date.getCallbackData()));
        assertThat(day.getText()).contains("Owner", "25").doesNotContain("Visitor");
        var visitor = callbackQueryHandler.handle(callback(other, date.getCallbackData()));
        assertThat(visitor.getText()).contains("Visitor", "35").doesNotContain("Owner");
        assertThat(callbackQueryHandler.handle(callback(owner, keyboard.getKeyboard().getFirst().getFirst().getCallbackData()))).isNull();
        var menu = tap(owner, day, ru ? "🗂 Фильтры" : "🗂 Filters");
        var checked = tap(owner, menu, ru ? "⬜ Семья" : "⬜ Family");
        var filtered = tap(owner, checked, ru ? "Показать (1)" : "Show (1)");
        assertThat(filtered.getText()).contains("Owner").doesNotContain("Visitor");
        var stats = commandRouter.route(update(owner, "/stats"));
        assertThat(stats.getText()).contains("Owner", "<pre>").doesNotContain("Visitor");
        var ageButton = ((InlineKeyboardMarkup) stats.getReplyMarkup()).getKeyboard().getFirst().get(1);
        var ages = callbackQueryHandler.handle(callback(owner, ageButton.getCallbackData()));
        assertThat(ages.getText()).contains(ru ? "Медиана: 25" : "Median: 25");
        assertThat(tap(owner, ages, ru ? "← Назад" : "← Back").getText()).isEqualTo(stats.getText());
        assertThat(friendService.getFriends(owner)).hasSize(1);
    }

    private Update update(long userId, String text) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);

        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(userId);
        when(message.getText()).thenReturn(text);
        when(message.hasText()).thenReturn(true);

        Update update = mock(Update.class);
        when(update.hasMessage()).thenReturn(true);
        when(update.getMessage()).thenReturn(message);
        return update;
    }

    private CallbackQuery callback(long userId, String data) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);

        MaybeInaccessibleMessage message = mock(MaybeInaccessibleMessage.class);
        when(message.getChatId()).thenReturn(userId);
        when(message.getMessageId()).thenReturn(1);

        CallbackQuery cq = mock(CallbackQuery.class);
        when(cq.getFrom()).thenReturn(user);
        when(cq.getData()).thenReturn(data);
        when(cq.getMessage()).thenReturn(message);
        return cq;
    }
}
