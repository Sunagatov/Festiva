package com.festiva.bot;

import com.festiva.command.Navigation;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.BotState;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MenuHistoryTest extends MessagesTestSupport {
    private final MenuHistory history = new MenuHistory();

    @ParameterizedTest @EnumSource(Lang.class)
    void unknownOldDecisionsCannotCancelTheActivePrompt(Lang lang) {
        var prompt = Navigation.backMarkup(lang, "ICS_CONFIRM:current");
        history.remember(1, 8, new MenuHistory.Reply(List.of(), null), prompt, BotState.WAITING_FOR_ICS_CONFIRM);
        for (var old : List.of("ICS_CONFIRM:old", "ICS_CANCEL:old", "QA:save:old", "QA:cancel:old",
                "CONFIRM_DELETE_ACCOUNT:old", "CANCEL_DELETE_ACCOUNT:old", "CONFIRM_REMOVE_id:old",
                "CANCEL_REMOVE_id:old", "H:delete:id:old", "H:keep:id:old")) {
            assertThat(history.stale(1, 7, old)).as(old).isTrue();
        }
        assertThat(history.stale(1, 8, "ICS_CONFIRM:current")).isFalse();
        assertThat(history.stale(1, 7, "NAV:home")).isFalse();
        // On restart, the database still owns the preview token.
        var restarted = new MenuHistory();
        restarted.remember(1, 9, new MenuHistory.Reply(List.of(), null), null, BotState.WAITING_FOR_ICS_CONFIRM);
        assertThat(restarted.stale(1, 8, "ICS_CONFIRM:current")).isFalse();
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void deletionForgetsOnlyTheOwnersSearchAndPrompt(Lang lang) {
        var reply = new MenuHistory.Reply(List.of("MORE_SEARCH"), "fixture");
        for (long user : List.of(1L, 2L)) {
            history.remember(user, 7, reply, Navigation.backMarkup(lang, "SEARCH_PAGE_1"), BotState.IDLE);
            history.remember(user, 8, reply, Navigation.backMarkup(lang, "NAV:list"), BotState.WAITING_FOR_SEARCH);
        }
        history.forget(1L);
        assertThat(history.search(1, 7)).isNull();
        assertThat(history.stale(1, 7, "SEARCH_PAGE_1")).isTrue();
        assertThat(history.differentPrompt(1, 7)).isFalse();
        assertThat(history.search(2, 7)).isEqualTo("fixture");
        assertThat(history.differentPrompt(2, 7)).isTrue();
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void backSkipsWritesAndRestoresTheSelectedGroupPage(Lang lang) {
        var path = List.of("NAV:events", "H:settings", "H:manage", "H:group:ru:0");
        var markup = Navigation.backMarkup(lang, "NAV:home");
        history.remember(1, 7, new MenuHistory.Reply(path, null), markup, BotState.IDLE);
        var page = history.callback(1, 7, "H:group:ru:1", markup, lang);
        assertThat(page).containsExactly("NAV:events", "H:settings", "H:manage", "H:group:ru:1");
        history.remember(1, 7, new MenuHistory.Reply(page, null), markup, BotState.IDLE);
        assertThat(history.callback(1, 7, "H:off:ru:1", markup, lang)).isEqualTo(page);
        assertThat(markup.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo("H:manage");
        assertThat(history.callback(1, 7, "H:manage", markup, lang)).containsExactly("NAV:events", "H:settings", "H:manage");
        assertThat(markup.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo("H:settings");
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void searchResultsCarryTheirOwnQueryAndReturnToSearch(Lang lang) {
        var prompt = Navigation.backMarkup(lang, "NAV:list");
        history.remember(1, 7, new MenuHistory.Reply(List.of("NAV:list", "MORE_SEARCH"), null), prompt, BotState.WAITING_FOR_SEARCH);
        var results = Navigation.backMarkup(lang, "NAV:home");
        var reply = history.reply(1, null, " Test ", BotState.WAITING_FOR_SEARCH, BotState.IDLE, results, lang);
        history.remember(1, 8, reply, results, BotState.IDLE);
        assertThat(results.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo("MORE_SEARCH");
        assertThat(history.search(1, 8)).isEqualTo("Test");
        assertThat(history.search(2, 8)).isNull();
        assertThat(history.stale(1, 7, "NAV:list")).isTrue();
        assertThat(history.stale(1, 8, "MORE_SEARCH")).isFalse();
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void aNewScreenInvalidatesOldFormAndEraseButtons(Lang lang) {
        for (var action : List.of("DATE_YEAR_1995", "FC:erase:test", "FC:unlink:test")) {
            var screen = Navigation.backMarkup(lang, action);
            var path = new MenuHistory.Reply(List.of("NAV:list"), null);
            var state = action.startsWith("DATE_") ? BotState.WAITING_FOR_EDIT_DATE : BotState.IDLE;
            history.remember(1, 7, path, screen, state);
            assertThat(history.stale(1, 7, action)).isFalse();
            assertThat(history.stale(2, 7, action)).isTrue();
            history.remember(1, 8, path, Navigation.backMarkup(lang, "NAV:home"), BotState.IDLE);
            assertThat(history.stale(1, 7, action)).isTrue();
        }
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void customEditBackAndTypedRetryKeepOriginalCard(Lang lang) {
        var edit = "FC:edit:abc:UP:7:all:1";
        var path = List.of("UP:7:all:1", "FC:open:abc:UP:7:all:1", edit);
        var markup = Navigation.backMarkup(lang, "EDIT_abc");
        history.remember(1, 7, new MenuHistory.Reply(path, null), markup, BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP);
        history.callback(1, 7, "CUSTOM_BACK", markup, lang);
        assertThat(markup.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo(edit);
        var retry = Navigation.backMarkup(lang, "EDIT_abc");
        history.reply(1, null, "31.02", BotState.WAITING_FOR_EDIT_DATE, BotState.WAITING_FOR_EDIT_DATE, retry, lang);
        assertThat(retry.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo(edit);
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void returningToListAfterRemovalCannotReopenDeletedFriend(Lang lang) {
        var path = List.of("NAV:list", "FC:open:abc:BV:LIST:DATE:0:0", "FC:edit:abc:BV:LIST:DATE:0:0");
        var markup = Navigation.backMarkup(lang, "LIST_SORT_DATE_0");
        history.remember(1, 7, new MenuHistory.Reply(path, null), markup, BotState.WAITING_FOR_REMOVE_CONFIRM);
        var result = history.callback(1, 7, "CONFIRM_REMOVE_abc:token", markup, lang);
        assertThat(result).noneMatch(s -> s.contains("abc"));
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void savingCityReturnsToSettingsWithoutReplayingTheChoice(Lang lang) {
        var path = List.of("MORE_BACK", "MORE_SETTINGS", "NAV:zone");
        var menu = com.festiva.command.handler.SettingsCommandHandler.menu(lang);
        history.remember(1, 7, new MenuHistory.Reply(path, null), menu, BotState.WAITING_FOR_CITY);
        assertThat(history.differentPrompt(1, 7)).isFalse();
        assertThat(history.differentPrompt(1, 8)).isTrue();
        assertThat(history.differentPrompt(2, 8)).isFalse();
        var saved = history.callback(1, 7, "SETTINGS_TZ_Europe/Samara", menu, lang);
        assertThat(saved).containsExactly("MORE_BACK", "MORE_SETTINGS");
        assertThat(menu.getKeyboard().getLast().getFirst().getCallbackData()).isEqualTo("MORE_BACK");
        history.remember(1, 7, new MenuHistory.Reply(saved, null), menu, BotState.IDLE);
        var alerts = Navigation.backMarkup(lang, "NAV:home");
        history.callback(1, 7, "NAV:alerts", alerts, lang);
        assertThat(alerts.getKeyboard().getFirst().getFirst().getCallbackData()).isEqualTo("MORE_SETTINGS");
    }
}
