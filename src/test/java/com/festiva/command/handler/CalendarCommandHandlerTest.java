package com.festiva.command.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.entity.RelationshipGroup;
import com.festiva.friend.handler.ListCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CalendarCommandHandlerTest extends MessagesTestSupport {
    private final FriendService friends = mock(FriendService.class);
    private final UserDateService dates = mock(UserDateService.class);
    private final UserPreferenceService preferences = mock(UserPreferenceService.class);
    private final CalendarCommandHandler calendar = new CalendarCommandHandler(friends, preferences, dates,
            new ListCommandHandler(friends, null, preferences, dates),
            new UpcomingBirthdaysCommandHandler(friends, null, preferences, dates),
            new JubileeCommandHandler(friends, null, preferences, dates),
            new BirthdayPeriodListService(friends, dates));

    @BeforeEach
    void before() {
        when(dates.todayFor(1L)).thenReturn(LocalDate.of(2027, 3, 1));
    }

    private CallbackResult show(String data, Lang lang) {
        var view = calendar.browse(data, 1L, lang);
        assertThat(view.text).isNotBlank();
        assertThat(view.markup.getKeyboard()).allSatisfy(row -> {
            assertThat(row).hasSizeBetween(1, 7);
            assertThat(row).allSatisfy(b -> {
                assertThat(b.getCallbackData().getBytes(StandardCharsets.UTF_8)).hasSizeBetween(1, 64);
                assertThat(b.getText()).isNotBlank();
            });
        });
        return view;
    }

    private String data(CallbackResult result, String label) {
        return result.markup.getKeyboard().stream().flatMap(List::stream)
                .filter(b -> b.getText().equals(label)).findFirst().orElseThrow(() -> new AssertionError(label)).getCallbackData();
    }

    @ParameterizedTest
    @EnumSource(Lang.class)
    void calendarAlignsEveryWeekdayAndDayAcrossLeapAndNormalYears(Lang lang) {
        for (int year : new int[]{2027, 2028}) {
            for (int m = 1; m <= 12; m++) {
                YearMonth month = YearMonth.of(year, m);
                var rows = show(BirthdayView.grid(month, 0).data(), lang).markup.getKeyboard();
                assertThat(rows.getFirst()).hasSize(7);
                assertThat(rows.getFirst().getFirst().getText()).isEqualTo(lang == Lang.EN ? "Mo" : "Пн");
                int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
                int weeks = Math.ceilDiv(month.lengthOfMonth() + offset, 7);
                assertThat(rows).hasSize(weeks + 4);
                for (int index = 0; index < weeks * 7; index++) {
                    var button = rows.get(1 + index / 7).get(index % 7);
                    int day = index - offset + 1;
                    if (!month.isValidDay(day)) assertThat(button.getCallbackData()).isEqualTo(BirthdayView.IGNORE);
                    else {
                        assertThat(button.getText()).isEqualTo(String.valueOf(day));
                        assertThat(button.getCallbackData()).contains(month.atDay(day).toString());
                    }
                }
            }
        }
    }

    @Test
    void leapDayUnknownYearAndNamesAreSafeAndDayUsesDisplayedYear() {
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(
                new Friend("<A&B>", 2000, 2, 29), new Friend("Unknown", null, 2, 29),
                new Friend("Regular", 1990, 2, 28)));
        var feb = show("BV:GRID:2027-02:0:0", Lang.EN);
        assertThat(feb.text).contains("&lt;A&amp;B&gt;", "Birthdays: 3");
        var day = show(data(feb, "28•"), Lang.EN);
        assertThat(day.text).contains("27 years", "Unknown", "Regular", "37 years").doesNotContain("<A&B>");
        var leap = show("BV:GRID:2028-02:0:0", Lang.EN);
        assertThat(show(data(leap, "29•"), Lang.EN).text).contains("28 years", "Unknown").doesNotContain("Regular");
        assertThat(show(data(leap, "4"), Lang.EN).text).contains("No birthdays");
        assertThat(show(data(day, "📅 Calendar"), Lang.EN).markup).isEqualTo(feb.markup);
    }

    @Test
    void monthNavigationCrossesYearAndTodayRechecksLocalDate() {
        var december = show("BV:GRID:2026-12:0:0", Lang.RU);
        var january = show(data(december, "▶"), Lang.RU);
        assertThat(january.text).contains("Январь 2027");
        assertThat(show(data(january, "◀"), Lang.RU).markup).isEqualTo(december.markup);
        assertThat(show(data(january, "Сегодня"), Lang.RU).text).contains("Март 2027");
    }

    @Test
    void fullHundredRecordsOnOneDayRespectMessageBoundsAndPagination() {
        var all = new ArrayList<Friend>();
        for (int i = 0; i < 100; i++) all.add(new Friend("&".repeat(96) + "%02d".formatted(i), null, 3, 15));
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(all);
        var grid = show(BirthdayView.TODAY, Lang.EN);
        assertThat(grid.text).contains("95 more").hasSizeLessThan(4096);
        for (String label : List.of("15•", "📋 List view")) {
            var current = show(data(grid, label), Lang.EN);
            for (int page = 1; page <= 10; page++) {
                assertThat(current.text.replace("&amp;", "&")).hasSizeLessThan(4096);
                assertThat(current.text).contains(page + " / 10", "&amp;" + "%02d".formatted(page * 10 - 1));
                if (page != 10) current = show(data(current, "▶"), Lang.EN);
            }
        }
    }

    @Test
    void everyRelationshipHasExactlyOneStableCategoryAndDistinctNull() {
        var groups = Arrays.asList(RelationshipGroup.values());
        assertThat(groups).flatExtracting(g -> g.choices).containsExactlyInAnyOrder(Relationship.values());
        assertThat(groups).extracting(g -> g.bit).doesNotHaveDuplicates();
        assertThat(RelationshipGroup.of(null)).isEqualTo(RelationshipGroup.NONE);
        assertThat(RelationshipGroup.of(Relationship.OTHER)).isEqualTo(RelationshipGroup.OTHERS);
    }

    @Test
    void multiSelectPreviewBackApplyResetAndPagingRetainContext() {
        var records = new ArrayList<Friend>();
        for (int i = 0; i < 10; i++) records.add(new Friend("Family" + i, null, 3, 2, Relationship.MUM));
        records.add(new Friend("Social", null, 3, 3, Relationship.FRIEND));
        records.add(new Friend("Business", null, 3, 5, Relationship.CLIENT));
        records.add(new Friend("No label", null, 3, 6));
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(records);
        var list = show("BV:LIST:DATE:0:0", Lang.EN);
        var filters = show(data(list, "🗂 Filters"), Lang.EN);
        var family = show(data(filters, "⬜ Family"), Lang.EN);
        var both = show(data(family, "⬜ Friends"), Lang.EN);
        assertThat(show(data(both, "← Back"), Lang.EN).markup).isEqualTo(list.markup);
        var applied = show(data(both, "Show (11)"), Lang.EN);
        var last = show(data(applied, "▶"), Lang.EN);
        assertThat(last.text).contains("Social", "2 / 2").doesNotContain("Business", "No label");
        var sorted = show(data(last, Messages.get(Lang.EN, Messages.LIST_SORT_NAME)), Lang.EN);
        assertThat(sorted.text).contains("Social").doesNotContain("Business", "No label");
        var calendarView = show(data(sorted, "📅 Calendar"), Lang.EN);
        assertThat(calendarView.text).contains("Birthdays: 11");
        var changed = show(data(calendarView, "🗂 Filters (2)"), Lang.EN);
        var reset = show(data(changed, "Reset"), Lang.EN);
        assertThat(reset.text).contains("Birthdays: 13");
        var none = show(data(filters, "⬜ Unspecified"), Lang.EN);
        assertThat(show(data(none, "Show (1)"), Lang.EN).text).contains("No label").doesNotContain("Family0");
        var pets = show(data(filters, "⬜ Pets"), Lang.EN);
        assertThat(show(data(pets, "Show (0)"), Lang.EN).text).contains("No matches");
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPCOMING:7", "THIS_MONTH:NAME", "MONTH:2027-03", "JUBILEE:-", "GRID:2027-03", "DAY:2027-03-02"})
    void filtersUseTheActualScreenPopulation(String scope) {
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(
                new Friend("Inside", 1997, 3, 2, Relationship.SON),
                new Friend("Outside", 1996, 4, 2, Relationship.SON),
                new Friend("Other", 1997, 3, 2, Relationship.FRIEND)));
        var draft = show("BV:" + scope + ":0:0:2", Lang.EN);
        var filtered = show(data(draft, "Show (1)"), Lang.EN);
        assertThat(filtered.text).contains("Inside").doesNotContain("Other", "Outside");
        if (scope.startsWith("UPCOMING")) {
            var next = filtered.markup.getKeyboard().getFirst().getLast().getCallbackData();
            assertThat(show(next, Lang.EN).text).contains("Inside").doesNotContain("Other");
        }
    }

    @Test
    void missedFilterCountsOnlyPastBirthdaysAndSurvivesResorting() {
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(
                new Friend("Yesterday", null, 2, 28, Relationship.SON),
                new Friend("Today", null, 3, 1, Relationship.DAD),
                new Friend("Business", null, 2, 28, Relationship.CLIENT)));
        var draft = show("BV:MISSED:DATE:0:0:2", Lang.EN);
        var applied = show(data(draft, "Show (1)"), Lang.EN);
        var byName = show(data(applied, Messages.get(Lang.EN, Messages.LIST_SORT_NAME)), Lang.EN);
        assertThat(byName.text).contains("Yesterday").doesNotContain("Business", "Today");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BV:", "BV:GRID:2027-13:0:0", "BV:DAY:2027-02-29:0:0",
            "BV:LIST:BAD:0:0", "BV:LIST:DATE:0:512", "BV:LIST:NAME:-1:1", "BV:TODAY:999",
            "BV:UPCOMING:9:0:0", "BV:LIST:DATE:0:0:-1", "BV:GRID:0000-10:0:0"})
    void invalidNavigationIsRejectedBeforeReadingBirthdays(String callback) {
        assertThat(calendar.browse(callback, 1L, Lang.EN).text).isEqualTo(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
        verifyNoInteractions(friends);
    }
}
