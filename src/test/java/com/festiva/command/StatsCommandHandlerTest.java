package com.festiva.command;

import com.festiva.command.handler.StatsCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.user.api.UserDateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("StatsCommandHandler")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class StatsCommandHandlerTest extends MessagesTestSupport {

    @Mock FriendService friendService;
    @Mock UserStateService userStateService;
    @Mock UserPreferenceService userPreferenceService;
    @Mock UserDateService userDateService;
    @InjectMocks StatsCommandHandler handler;

    @BeforeEach
    void defaultLang() {
        lenient().when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.EN);
        lenient().when(userDateService.todayFor(anyLong())).thenReturn(LocalDate.now());
    }

    @Test
    @DisplayName("with friends → response contains friend count and next birthday name")
    void withFriends_containsCountAndNextName() {
        LocalDate today = LocalDate.of(2026, 3, 12);
        when(userDateService.todayFor(1L)).thenReturn(today);
        when(friendService.getFriends(1L)).thenReturn(List.of(
                new Friend("Maria", today.plusDays(3).minusYears(30)),
                new Friend("Bob", today.plusDays(10).minusYears(25)),
                new Friend("Cara", LocalDate.of(1998, 3, 1)),
                new Friend("Dana", LocalDate.of(1995, 3, 5))));

        String text = handler.handle(update()).getText();
        assertThat(text).isEqualTo("""
                📊 <b>Explore your friends' birthday statistics</b>
                👥 Total entries: <b>4</b>
                🎂 Maria — <b>in 3 days</b>
                📅 This month: <b>4</b>""");
    }

    @Test
    @DisplayName("stats screen → includes back to more action")
    void stats_includesBackToMoreAction() {
        when(friendService.getFriends(1L)).thenReturn(List.of());

        var result = handler.handle(update());
        var markup = (InlineKeyboardMarkup) result.getReplyMarkup();

        assertThat(markup).isNotNull();
        assertThat(markup.getKeyboard().get(2).getFirst().getCallbackData())
                .isEqualTo("LIST_SORT_DATE_0");
        assertThat(markup.getKeyboard().getLast().getFirst().getCallbackData())
                .isEqualTo(com.festiva.command.handler.MoreCommandHandler.CALLBACK_BACK);
    }

    @Test
    @DisplayName("no friends → response contains 0 and dash for next birthday")
    void noFriends_containsZeroAndDash() {
        when(friendService.getFriends(1L)).thenReturn(List.of());

        String text = handler.handle(update()).getText();
        assertThat(text).contains("👥 Total entries: <b>0</b>");
        assertThat(text).contains("🎂 Next birthday: —");
        assertThat(text).contains("📅 This month: <b>0</b>");
    }

    @Test
    @DisplayName("friend with birthday today → shown with cake emoji")
    void birthdayToday_shownWithCakeEmoji() {
        LocalDate today = LocalDate.of(2026, 3, 12);
        when(userDateService.todayFor(1L)).thenReturn(today);
        when(friendService.getFriends(1L)).thenReturn(List.of(
                new Friend("Carol", today.minusYears(20))));

        String text = handler.handle(update()).getText();
        assertThat(text).contains("🎂 Carol — <b>today</b>");
    }

    @Test
    @DisplayName("with friends RU → response contains friend count")
    void withFriends_ru_containsCount() {
        when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.RU);
        LocalDate today = LocalDate.of(2026, 3, 12);
        when(userDateService.todayFor(1L)).thenReturn(today);
        when(friendService.getFriends(1L)).thenReturn(List.of(
                new Friend("Alice", today.plusDays(1).minusYears(30))));
        String text = handler.handle(update()).getText();
        assertThat(text).isEqualTo("""
                📊 <b>Посмотрите статистику ваших контактов</b>
                👥 Всего записей: <b>1</b>
                🎂 Alice — <b>завтра</b>
                📅 В этом месяце: <b>1</b>""");
    }

    @Test
    void relationshipsAreAvailableOnDemandWithoutBarsOrEmptyCategories() {
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2027, 3, 1));
        var student = new Friend("Sample", 1997, 1, 4, Relationship.STUDENT);
        student.setNotifyEnabled(false);
        when(friendService.getFriends(1L)).thenReturn(List.of(student,
                new Friend("<&>", null, 3, 1), new Friend("Cat", 2024, 6, 2, Relationship.PET)));
        String text = handler.handle(update()).getText();
        assertThat(text).contains("&lt;&amp;&gt;").doesNotContain("<&>", "Study", "Pets", "Milestones", "Reminders");
        var detail = handler.details("STATS:REL", 1L, Lang.EN);
        assertThat(detail.text).contains("Study &amp; sport: <b>1</b>", "Pets: <b>1</b>", "Unspecified: <b>1</b>")
                .doesNotContain("<pre>", "█", "Family", "Sample");
        assertThat(detail.markup.getKeyboard().getFirst().getFirst().getCallbackData()).isEqualTo("MORE_STATS");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"2,дня", "5,дней", "11,дней", "14,дней", "21,день", "22,дня", "111,дней"})
    void russianCountdownUsesCorrectDayForm(int days, String unit) {
        when(userPreferenceService.getLanguage(1L)).thenReturn(Lang.RU);
        LocalDate today = LocalDate.of(2027, 1, 1);
        when(userDateService.todayFor(1L)).thenReturn(today);
        when(friendService.getFriends(1L)).thenReturn(List.of(new Friend("Alex", today.plusDays(days).minusYears(12))));
        assertThat(handler.handle(update()).getText()).contains("через " + days + " " + unit);
    }

    @Test
    void ageStatisticsUseLocalAgeExcludePetsAndUnknownYearsAndHandleEmptyData() {
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2027, 2, 28));
        List<Friend> people = List.of(new Friend("A", 2000, 2, 29), new Friend("B", 1986, 2, 28),
                new Friend("C", 2005, 3, 1), new Friend("D", 1994, 3, 1),
                new Friend("Cat", 2025, 1, 1, Relationship.PET), new Friend("X", null, 2, 28));
        when(friendService.getFriends(1L)).thenReturn(people);
        assertThat(handler.details("STATS:AGES", 1L, Lang.EN).text)
                .contains("Mean: 30.2", "Median: 29.5", "Youngest: 21", "Oldest: 41", "Unknown year: 1");
        assertThat(handler.details("STATS:AGES", 1L, Lang.RU).text).contains("Медиана: 29,5", "Год неизвестен: 1");
        when(friendService.getFriends(1L)).thenReturn(people.subList(4, 6));
        assertThat(handler.details("STATS:AGES", 1L, Lang.EN).text).contains("No known ages yet.");
    }

    @Test
    void monthlyAndZodiacTotalsIncludeUnknownYearsAcrossYearBoundary() {
        when(friendService.getFriends(1L)).thenReturn(List.of(
                new Friend("A", null, 1, 19), new Friend("B", null, 1, 20), new Friend("C", null, 12, 28)));
        var months = handler.details("STATS:MONTHS", 1L, Lang.EN);
        assertThat(months.text).contains("January: <b>2</b>", "December: <b>1</b>").doesNotContain("<pre>", "█");
        assertThat(handler.details("STATS:ZODIAC", 1L, Lang.RU).text)
                .contains("Козерог: <b>2</b>", "Водолей: <b>1</b>").doesNotContain("<pre>", "█");
        assertThat(months.markup.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo("MORE_STATS");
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
