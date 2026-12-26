package com.festiva.command.handler;

import com.festiva.command.Navigation;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.state.BotState;
import com.festiva.command.MessageBuilder;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.ArrayList;
import java.util.Set;
import java.util.List;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class SettingsCommandHandler implements StatefulCommandHandler {

    public static final String SETTINGS_HOUR_PREFIX = "SETTINGS_HOUR_";
    public static final String SETTINGS_TZ_PREFIX   = "SETTINGS_TZ_";
    public static final String SETTINGS_TZ_REGION_PREFIX = "SETTINGS_TZ_REGION_";

    public static final String REGION_EUROPE = "EUROPE";
    public static final String REGION_ASIA = "ASIA";
    public static final String REGION_AMERICAS = "AMERICAS";
    public static final String REGION_AFRICA = "AFRICA";
    public static final String REGION_PACIFIC = "PACIFIC";
    public static final String REGION_UTC = "UTC";

    private final UserPreferenceService userPreferenceService;

    @Override public Set<BotState> handledStates() { return Set.of(BotState.WAITING_FOR_CITY); }

    @Override public SendMessage handleState(Update update) {
        var message = update.getMessage();
        long user = message.getFrom().getId();
        var result = CityPicker.search(message.getText(), userPreferenceService.getTimezone(user), userPreferenceService.getLanguage(user));
        return MessageBuilder.html(message.getChatId(), result.text, result.markup);
    }

    @Override
    public String command() { return "/settings"; }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        int currentHour = userPreferenceService.getNotifyHour(userId);
        String currentTz = userPreferenceService.getTimezone(userId);
        String text = Messages.get(lang, Messages.SETTINGS_HEADER) + "\n\n"
                + Messages.get(lang, "nav_clock", currentHour, currentTz);
        return MessageBuilder.html(chatId, text, menu(lang));
    }

    public static InlineKeyboardMarkup menu(Lang lang) {
        return InlineKeyboardMarkup.builder().keyboard(List.of(
                Navigation.row(lang, "intervals", "NAV:alerts"),
                Navigation.row(lang, "nav_event_alerts", "H:settings"),
                Navigation.row(lang, "nav_hour", "NAV:hour"),
                Navigation.row(lang, "nav_zone", "NAV:zone"),
                Navigation.row(lang, Messages.MORE_LANGUAGE_BTN, MoreCommandHandler.CALLBACK_LANGUAGE),
                Navigation.row(lang, "nav_privacy", "NAV:data"),
                Navigation.back(lang, "NAV:home"))).build();
    }

    public static InlineKeyboardMarkup hours(int activeHour, Lang lang) {
        var rows = new ArrayList<>(hourKeyboard(activeHour).getKeyboard());
        rows.add(Navigation.back(lang, MoreCommandHandler.CALLBACK_SETTINGS));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static InlineKeyboardMarkup hourKeyboard(int activeHour) {
        // Order: morning first (06-23), then night (00-05) so popular times appear at top
        int[] order = {6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,0,1,2,3,4,5};
        List<InlineKeyboardRow> rows = new ArrayList<>();
        InlineKeyboardRow row = new InlineKeyboardRow();
        for (int h : order) {
            row.add(btn(h, activeHour));
            if (row.size() == 4) { rows.add(row); row = new InlineKeyboardRow(); }
        }
        if (!row.isEmpty()) rows.add(row);
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private static InlineKeyboardButton btn(int hour, int activeHour) {
        String emoji = hour >= 6 && hour < 12 ? "☀️" : hour >= 12 && hour < 18 ? "🌤" : hour >= 18 ? "🌙" : "🌚";
        String label = (hour == activeHour ? "✅ " : "") + emoji + " " + String.format("%02d:00", hour);
        return InlineKeyboardButton.builder().text(label).callbackData(SETTINGS_HOUR_PREFIX + hour).build();
    }
}
