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
}
