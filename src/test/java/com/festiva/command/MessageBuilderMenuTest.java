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
}
