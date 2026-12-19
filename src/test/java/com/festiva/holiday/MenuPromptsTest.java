package com.festiva.holiday;

import com.festiva.bot.CallbackResult;
import com.festiva.command.Navigation;
import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.command.handler.SettingsCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MenuPromptsTest extends MessagesTestSupport {
    private String label(InlineKeyboardMarkup keyboard, String action) {
        return keyboard.getKeyboard().stream().flatMap(List::stream)
                .filter(b -> action.equals(b.getCallbackData())).findFirst().orElseThrow().getText();
    }

    private void checkButtons(InlineKeyboardMarkup keyboard) {
        assertThat(keyboard.getKeyboard()).flatExtracting(row -> row).allSatisfy(button ->
                assertThat(button.getText()).isNotBlank().doesNotContain("<b>", "</b>", "\n", "nav_", "holiday_"));
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void headingsExplainTheActionWithoutLengtheningButtons(Lang lang) {
        boolean ru = lang == Lang.RU;
        var home = Navigation.menu("NAV:home", lang);
        assertThat(label(home.markup, "NAV:events")).isEqualTo(ru ? "🎉 Праздники" : "🎉 Events");
        assertThat(Navigation.menu("NAV:events", lang).text)
                .contains(ru ? "Выберите интересующий вас раздел" : "Choose what you'd like to explore");
        assertThat(Messages.get(lang, "up_title")).contains(ru ? "Посмотрите, какие события вас ждут" : "See what's coming up");
        assertThat(Messages.get(lang, "pick_card")).contains(ru ? "Выберите друга" : "Select a friend");
        assertThat(Messages.get(lang, Messages.MORE_HEADER)).contains(ru ? "Выберите" : "Choose");
        assertThat(Messages.get(lang, Messages.SETTINGS_HEADER)).contains(ru ? "Настройте" : "Customize");
        var settings = SettingsCommandHandler.menu(lang);
        assertThat(label(settings, "NAV:hour")).isEqualTo(ru ? "⏰ Время уведомлений" : "⏰ Reminder time");
        assertThat(Messages.get(lang, "hour_prompt")).contains(ru ? "Выберите" : "Choose");
        checkButtons(settings);
        checkButtons(MoreCommandHandler.keyboard(lang));
        for (String key : List.of("add", "events", "help", "data", "alerts", "import", "files")) {
            CallbackResult screen = Navigation.menu("NAV:" + key, lang);
            assertThat(screen.text).contains("<b>", "</b>").doesNotContain("nav_", "help_title");
            checkButtons(screen.markup);
        }
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void eachCategoryHasItsOwnLocalizedPromptAndKeepsItsShortLabel(Lang lang) {
        var views = new HolidayViews(lang, LocalDate.of(2026, 12, 19), new HolidaySettings());
        var home = views.home();
        checkButtons(home.markup);
        for (String group : HolidayCalendar.GROUPS) {
            var title = views.category(group, 0).text;
            assertThat(title).contains(lang == Lang.RU ? "Выберите" : "Choose").doesNotContain("holiday_");
            assertThat(label(home.markup, "H:cat:" + group + ":0"))
                    .startsWith(Messages.get(lang, "holiday_" + group) + " · 0/").doesNotContain("Выберите", "Choose");
        }
        assertThat(views.category("personal", 0).text).contains(lang == Lang.RU ? "Управляйте" : "Manage");
        assertThat(views.category("soon", 0).text).contains(lang == Lang.RU ? "Посмотрите" : "See");
        assertThat(views.alerts("09:00", "Europe/Moscow").text)
                .contains(lang == Lang.RU ? "Выберите" : "Choose", "09:00", "Europe/Moscow");
    }
}
