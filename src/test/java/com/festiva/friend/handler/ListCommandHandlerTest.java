package com.festiva.friend.handler;

import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("ListCommandHandler")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class ListCommandHandlerTest extends MessagesTestSupport {
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);


    @Mock FriendService friendService;
    @Mock UserPreferenceService userPreferenceService;
    @Mock UserDateService userDateService;
    @InjectMocks ListCommandHandler handler;

    @BeforeEach
    void defaults() {
        lenient().when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.EN);
        lenient().when(userDateService.todayFor(anyLong())).thenReturn(TODAY);
    }

    @Test
    @DisplayName("empty friend list → returns friends-empty message")
    void emptyList_returnsFriendsEmptyMessage() {
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of());

        SendMessage result = handler.handle(update());

        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.FRIENDS_EMPTY));
        var markup = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(markup).isNotNull();
        assertThat(markup.getKeyboard().getFirst().getFirst().getText())
                .isEqualTo(Messages.get(Lang.EN, Messages.REMOVE_EMPTY_ADD));
        assertThat(markup.getKeyboard().getFirst().getFirst().getCallbackData())
                .isEqualTo(com.festiva.friend.api.FriendAction.ACTION_ADD);
    }

    @Test
    @DisplayName("friend whose birthday already passed this year → shows 'turned' label")
    void birthdayPassed_showsTurnedLabel() {
        Friend friend = new Friend("Alice", TODAY.minusDays(1).minusYears(30));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("Alice");
        assertThat(text).contains("<b>Alice</b>");
        assertThat(text).doesNotContain("🎂 <b>Alice</b>");
        assertThat(text).contains("\n↳ ");
        assertThat(text).contains("↳ ");
        assertThat(text).contains(" 30");
        assertThat(text).doesNotContain("turned <b>30</b>");
        assertThat(text).doesNotContain("in 3");
        assertThat(text).doesNotContain("in 36");
        assertThat(text).doesNotContain("in 30");
    }

    @Test
    @DisplayName("friend whose birthday is still ahead this year → shows 'will turn' label")
    void birthdayAhead_showsWillTurnLabel() {
        Friend friend = new Friend("Bob", TODAY.plusDays(1).minusYears(30));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("Bob");
        assertThat(text).contains("<b>Bob</b>");
        assertThat(text).doesNotContain("🎂 <b>Bob</b>");
        assertThat(text).contains("\n↳ ");
        assertThat(text).contains("in 1 day");
        assertThat(text).contains("turns <b>30</b>");
        assertThat(text).doesNotContain("·");
    }

    @Test
    void januaryBirthdayIsStillInTheCelebratedSectionOnNewYearsEve() {
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2026, 12, 31));
        var friend = new Friend("Example", LocalDate.of(1997, 1, 1));

        assertThat(handler.buildText(List.of(friend), Lang.EN, true, 0, 1L, true))
                .contains(Messages.get(Lang.EN, Messages.LIST_CELEBRATED_HEADER), " 29")
                .doesNotContain(Messages.get(Lang.EN, Messages.LIST_UPCOMING_HEADER), "turns");
    }

    @Test
    @DisplayName("friend whose birthday is today → shows 'turned' label, not 'will turn'")
    void birthdayToday_showsTurnedLabel() {
        Friend friend = new Friend("Carol", TODAY.minusYears(30));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("Carol");
        assertThat(text).contains("🎂 <b>Carol</b>");
        assertThat(text).contains("\n↳ ");
        assertThat(text).contains("today");
        assertThat(text).contains("  today");
        assertThat(text).contains(" 30");
        assertThat(text).doesNotContain("·");
        assertThat(text).doesNotContain("currently");
    }

    @Test
    @DisplayName("mixed list → only today's birthday gets cake highlight")
    void mixedList_onlyTodayGetsCakeHighlight() {
        Friend todayFriend = new Friend("Carol", TODAY.minusYears(30));
        Friend upcomingFriend = new Friend("Bob", TODAY.plusDays(1).minusYears(30));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(todayFriend, upcomingFriend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("🎂 <b>Carol</b>");
        assertThat(text).contains("<b>Bob</b>");
        assertThat(text).doesNotContain("🎂 <b>Bob</b>");
    }

    @Test
    @DisplayName("celebrated friend → omits long next-birthday countdown")
    void celebratedFriend_omitsNextBirthdayCountdown() {
        LocalDate today = LocalDate.of(2026, 5, 1);
        when(userDateService.todayFor(1L)).thenReturn(today);
        Friend friend = new Friend("Ayrat", LocalDate.of(1996, 2, 26));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("─── Already celebrated ───");
        assertThat(text).contains("↳ 26 Feb 1996");
        assertThat(text).contains("♓ 30");
        assertThat(text).doesNotContain("in 301 days");
    }

    @Test
    @DisplayName("relationship is shown with its own emoji on the name line")
    void relationship_shownWithItsEmoji() {
        Friend friend = new Friend("Galiya", TODAY.plusDays(1).minusYears(30),
                com.festiva.friend.entity.Relationship.AUNT);
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("<b>Galiya</b> 👩 Aunt");
        assertThat(text).doesNotContain("💞");
    }

    @Test
    @DisplayName("russian month labels are capped at three letters")
    void russianMonthLabels_areThreeLetters() {
        when(userPreferenceService.getLanguage(1L)).thenReturn(Lang.RU);
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2026, 5, 1));
        Friend friend = new Friend("Ayrat", LocalDate.of(1996, 2, 26));
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));

        String text = handler.handle(update()).getText();

        assertThat(text).contains("↳ 26 Фев 1996");
        assertThat(text).doesNotContain("Февр");
    }

    @Test
    @DisplayName("empty list RU → returns RU friends-empty")
    void emptyList_ru_returnsFriendsEmpty() {
        when(userPreferenceService.getLanguage(1L)).thenReturn(Lang.RU);
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of());
        SendMessage result = handler.handle(update());
        assertThat(result.getText()).contains(Messages.get(Lang.RU, Messages.FRIENDS_EMPTY));
        var markup = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(markup.getKeyboard().getFirst().getFirst().getText())
                .isEqualTo(Messages.get(Lang.RU, Messages.REMOVE_EMPTY_ADD));
    }

    @Test
    @DisplayName("with friends → keyboard has sort buttons")
    void withFriends_keyboardHasSortButtons() {
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(
                new Friend("Alice", TODAY.plusDays(1).minusYears(30))));
        var markup = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup)
                handler.handle(update()).getReplyMarkup();
        assertThat(markup).isNotNull();
        assertThat(markup.getKeyboard().getFirst()).hasSize(2);
    }

    @Test
    @DisplayName("stale page callback is clamped to the last available page")
    void stalePage_isClamped() {
        List<Friend> friends = java.util.stream.IntStream.rangeClosed(1, 11)
                .mapToObj(i -> new Friend("Friend " + i, LocalDate.of(1990, 1, Math.min(i, 28))))
                .toList();

        String text = handler.buildText(friends, Lang.EN, false, 99, 1L);
        var keyboard = handler.keyboard(Lang.EN, false, 99, friends.size());

        assertThat(text).contains(Messages.get(Lang.EN, Messages.LIST_PAGE, 3, 3));
        assertThat(keyboard.getKeyboard()).flatExtracting(row -> row)
                .extracting(org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton::getCallbackData)
                .contains(ListCommandHandler.LIST_PAGE_PREFIX + "NAME_1")
                .doesNotContain(ListCommandHandler.LIST_PAGE_PREFIX + "NAME_100");
    }

    private Update update() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(1L);
        Update update = mock(Update.class);
        when(update.getMessage()).thenReturn(message);
        return update;
    }
}
