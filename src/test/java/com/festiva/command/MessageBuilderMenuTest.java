package com.festiva.command;

import com.festiva.i18n.Lang;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MessageBuilderMenuTest {

    @Test
    void mainMenuHasSixActionsInBothLanguages() {
        assertThat(MessageBuilder.mainMenu(Lang.EN).getKeyboard())
                .flatExtracting(row -> row)
                .extracting(button -> button.getText())
                .containsExactly("➕ Add", "🎉 Events", "👥 Friends", "🔔 Upcoming", "⚙️ Settings", "☰ More");

        assertThat(MessageBuilder.mainMenu(Lang.RU).getKeyboard())
                .flatExtracting(row -> row)
                .extracting(button -> button.getText())
                .containsExactly("➕ Добавить", "🎉 Праздники", "👥 Друзья", "🔔 Ближайшие", "⚙️ Настройки", "☰ Ещё");
    }

    @Test
    void thisMonthLabelsRouteToTheNewCommand() {
        assertThat(MessageBuilder.LABEL_TO_COMMAND)
                .containsEntry("📅 This month", "/thismonth")
                .containsEntry("📅 Этот месяц", "/thismonth");
    }

    @Test
    void replyAndInlineKeyboardsUseTheSameLabelsWithTheExpectedDestinations() {
        for (Lang lang : Lang.values()) {
            var labels = MessageBuilder.mainMenu(lang).getKeyboard().stream()
                    .flatMap(java.util.List::stream).map(button -> button.getText()).toList();
            var inline = Navigation.menu("NAV:home", lang).markup.getKeyboard();
            assertThat(inline).hasSize(3).allSatisfy(row -> assertThat(row).hasSize(2));
            assertThat(inline).flatExtracting(row -> row).extracting(button -> button.getText())
                    .containsExactlyElementsOf(labels);
            assertThat(inline).flatExtracting(row -> row).extracting(button -> button.getCallbackData())
                    .containsExactly("NAV:add", "NAV:events", "NAV:list", "UP:30:all:0", "MORE_SETTINGS", "MORE_BACK");
            assertThat(labels).extracting(label -> MessageBuilder.LABEL_TO_COMMAND.get(label))
                    .containsExactly("NAV:add", "NAV:events", "/list", "/upcoming", "/settings", "/more");
        }
    }
}
