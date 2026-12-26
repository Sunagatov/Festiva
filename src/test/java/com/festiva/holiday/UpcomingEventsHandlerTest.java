package com.festiva.holiday;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class UpcomingEventsHandlerTest extends MessagesTestSupport {
    private final FriendService friends = mock(FriendService.class);
    private final UserPreferenceService preferences = mock(UserPreferenceService.class);
    private final UserDateService dates = mock(UserDateService.class);
    private final UpcomingEventsHandler handler = new UpcomingEventsHandler(friends, preferences, dates);

    private List<String> targets(CallbackResult result) {
        return result.markup.getKeyboard().stream().flatMap(List::stream).map(b -> b.getCallbackData()).toList();
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void mergesOwnerDatesAcrossNewYearAndFiltersBeforePaging(Lang lang) {
        when(dates.todayFor(1)).thenReturn(LocalDate.of(2026, 12, 25));
        var settings = new HolidaySettings();
        String id = "abcdef0123456789abcdef01";
        settings.personal().put(id, new HolidaySettings.Personal("custom", "Test", 12, 28, null));
        settings.enabled().addAll(List.of(id, "newyear"));
        when(preferences.holidays(1)).thenReturn(settings);
        var today = new Friend("Sample", null, 12, 25);
        today.setId("sample");
        var later = new Friend("Later", null, 1, 24);
        later.setId("later");
        when(friends.getFriends(1)).thenReturn(List.of(later, today));
        var all = handler.browse("UP:30:all:0", 1, lang);
        assertThat(targets(all)).startsWith("FC:open:sample:UP:30:all:0", "H:view:" + id + ":UP:30:all:0",
                "H:view:newyear:UP:30:all:0", "FC:open:later:UP:30:all:0")
                .noneMatch(t -> t.contains("eve:"));
        assertThat(targets(handler.browse("UP:0:all:0", 1, lang)))
                .startsWith("FC:open:sample:UP:0:all:0").noneMatch(t -> t.startsWith("H:") || t.contains("later"));
        var seven = handler.browse("UP:7:all:0", 1, lang);
        assertThat(targets(seven)).startsWith("FC:open:sample:UP:7:all:0", "H:view:" + id + ":UP:7:all:0",
                "H:view:newyear:UP:7:all:0").noneMatch(t -> t.contains("birthdays") || t.contains("other"));
        assertThat(targets(handler.browse("UP:7:other:0", 1, lang))).isEqualTo(targets(seven));
        assertThat(targets(handler.browse("UP:7:birthdays:0", 1, lang))).isEqualTo(targets(seven));
        assertThat(seven.markup.getKeyboard().getFirst().getFirst().getText())
                .startsWith(lang == Lang.EN ? "Today" : "Сегодня");
    }

    @Test void clampsStalePagesAndObservesLeapBirthday() {
        when(dates.todayFor(1)).thenReturn(LocalDate.of(2027, 2, 28));
        when(friends.getFriends(1)).thenReturn(java.util.stream.IntStream.range(0, 6).mapToObj(i -> {
            var friend = new Friend("Sample " + i, 2000, 2, 29);
            friend.setId("sample" + i);
            return friend;
        }).toList());
        when(preferences.holidays(1)).thenReturn(new HolidaySettings());
        var last = handler.browse("UP:0:birthdays:9999", 1, Lang.EN);
        assertThat(targets(last)).startsWith("FC:open:sample5:UP:0:all:1").contains("UP:0:all:0");
        verify(preferences).holidays(1);
    }

    @Test void rejectsForgedNavigationBeforeReadingPrivateData() {
        for (var data : List.of("UP:1:all:0", "UP:7:all:-1", "UP:0:all:0:extra", "UP:0:delete:0", "UP:30:all:99999")) {
            assertThat(handler.browse(data, 1, Lang.EN).markup).isNull();
        }
        verifyNoInteractions(friends, preferences, dates);
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void keepsValidEventsNavigableAndWarnsInsteadOfClaimingAnEmptyList(Lang lang) {
        var date = LocalDate.of(2026, 12, 31);
        when(dates.todayFor(1)).thenReturn(date);
        var settings = new HolidaySettings();
        settings.personal().put("invalid", new HolidaySettings.Personal("custom", "Fixture", 2, 30, null));
        settings.enabled().addAll(List.of("invalid", "newyear"));
        when(preferences.holidays(1)).thenReturn(settings);
        var invalid = new Friend("Invalid", 2000, 1, 1);
        invalid.setBirthMonth(13);
        when(friends.getFriends(1)).thenReturn(List.of(invalid));

        String warning = lang == Lang.EN ? "Some events" : "некоторые события";
        var all = handler.browse("UP:7:all:0", 1, lang);
        assertThat(targets(all)).startsWith("H:view:newyear:UP:7:all:0");
        assertThat(all.text).contains(warning);
        assertThat(handler.browse("UP:7:birthdays:0", 1, lang).text)
                .contains(warning).doesNotContain("No events", "событий нет");
        var views = new HolidayViews(lang, date, settings);
        assertThat(views.category("personal", 0).text).contains(warning).doesNotContain("Пока пусто", "No events");
        assertThat(views.category("soon", 0).text).contains(warning);
    }
}
