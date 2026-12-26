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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BirthdayFilterHandlerTest extends MessagesTestSupport {
    private final FriendService friends = mock(FriendService.class);
    private final UserDateService dates = mock(UserDateService.class);
    private final UserPreferenceService preferences = mock(UserPreferenceService.class);
    private final BirthdayFilterHandler filtersHandler = new BirthdayFilterHandler(friends, dates,
            new ListCommandHandler(friends, preferences, dates),
            new UpcomingBirthdaysCommandHandler(friends, preferences, dates),
            new JubileeCommandHandler(friends, preferences, dates),
            new BirthdayPeriodListService(friends, dates));

    @BeforeEach
    void before() {
        when(dates.todayFor(1L)).thenReturn(LocalDate.of(2027, 3, 1));
    }

    private CallbackResult show(String data, Lang lang) {
        var view = filtersHandler.browse(data, 1L, lang);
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
    void filteredMonthKeepsListLayoutStoredLeapDateAndSafePagination(Lang lang) {
        var all = new ArrayList<Friend>();
        for (int i = 0; i < 100; i++) {
            all.add(new Friend("<&>" + "%02d".formatted(i), null, 2, 29, Relationship.DAD));
        }
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(all);
        var current = show("BV:MONTH:2027-02:0:2", lang);
        for (int page = 1; page <= 10; page++) {
            assertThat(current.text).contains(page + " / 10", "&lt;&amp;&gt;" + "%02d".formatted(page * 10 - 1), "29 ")
                    .doesNotContain("<&>").hasSizeLessThan(4096);
            if (page < 10) current = show(data(current, "▶"), lang);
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
        var middle = show(data(applied, "Next ▶"), Lang.EN);
        var last = show(data(middle, "Next ▶"), Lang.EN);
        assertThat(last.text).contains("Social", "3 / 3").doesNotContain("Business", "No label");
        var sorted = show(data(last, Messages.get(Lang.EN, "list_by_name")), Lang.EN);
        assertThat(sorted.text).contains("Social").doesNotContain("Business", "No label");
        var changed = show(data(sorted, "🗂 Filters (2)"), Lang.EN);
        var reset = show(data(changed, "Reset"), Lang.EN);
        assertThat(reset.text).contains("Business", "Family0");
        var none = show(data(filters, "⬜ Unspecified"), Lang.EN);
        assertThat(show(data(none, "Show (1)"), Lang.EN).text).contains("No label").doesNotContain("Family0");
        var pets = show(data(filters, "⬜ Pets"), Lang.EN);
        assertThat(show(data(pets, "Show (0)"), Lang.EN).text).contains("No matches");
    }

    @Test
    void savedFiltersIncludeNewRelationshipsWithoutChangingExistingCategories() {
        when(friends.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(
                new Friend("Original", null, 3, 1, Relationship.MOTHER_IN_LAW),
                new Friend("InLaw", null, 3, 2, Relationship.HUSBANDS_MOTHER),
                new Friend("Cousin", null, 3, 3, Relationship.MALE_SECOND_COUSIN),
                new Friend("Partner", null, 3, 4, Relationship.GIRLFRIEND)));
        assertThat(show("BV:LIST:DATE:0:4", Lang.RU).text)
                .contains("Original", "Тёща", "InLaw", "Свекровь", "Cousin", "Троюродный брат")
                .doesNotContain("Partner");
        assertThat(show("BV:LIST:DATE:0:1", Lang.EN).text)
                .contains("Partner", "Girlfriend").doesNotContain("Original", "InLaw", "Cousin");
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPCOMING:7", "THIS_MONTH:NAME", "MONTH:2027-03", "JUBILEE:-"})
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
    @ValueSource(strings = {"BV:", "BV:GRID:2027-03:0:0", "BV:DAY:2027-02-28:0:0", "BV:TODAY",
            "BV:MONTH:2027-13:0:0",
            "BV:LIST:BAD:0:0", "BV:LIST:DATE:0:512", "BV:LIST:NAME:-1:1", "BV:TODAY:999",
            "BV:UPCOMING:9:0:0", "BV:LIST:DATE:0:0:-1", "BV:MONTH:0000-10:0:0"})
    void invalidNavigationIsRejectedBeforeReadingBirthdays(String callback) {
        assertThat(filtersHandler.browse(callback, 1L, Lang.EN).text).isEqualTo(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
        verifyNoInteractions(friends);
    }
}
