package com.festiva.holiday;

import com.festiva.bot.CallbackResult;
import com.festiva.command.Navigation;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.ArrayList;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.holiday.HolidayCalendar.GROUPS;
import static com.festiva.holiday.HolidayCalendar.RULES;

/** The draft travels on the buttons. Only Continue subscribes the owner. */
public final class HolidaySetup {
    private HolidaySetup() {}

    public static CallbackResult first(String token, Lang lang) {
        return choices(token, lang, 1 << GROUPS.indexOf("international"));
    }

    static CallbackResult choices(String token, Lang lang, int mask) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (int i = 0; i < GROUPS.size(); i++) {
            int bit = 1 << i;
            String label = ((mask & bit) == 0 ? "⬜ " : "✅ ") + Messages.get(lang, "holiday_" + GROUPS.get(i));
            rows.add(new InlineKeyboardRow(button(label, "H:setup:" + token + ":" + (mask ^ bit))));
        }
        rows.add(Navigation.row(lang, "holiday_continue", "H:apply:" + token + ":" + mask));
        rows.add(Navigation.row(lang, "holiday_skip", "H:apply:" + token + ":0"));
        return new CallbackResult(Messages.get(lang, "holiday_setup"),
                InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    static int validate(HolidaySettings settings, String token, String value) {
        if (!token.equals(settings.setupId()) || !value.matches("[0-9]{1,3}")) throw new IllegalArgumentException();
        int mask = Integer.parseInt(value);
        if (mask >= (1 << GROUPS.size())) throw new IllegalArgumentException();
        return mask;
    }

    static void apply(HolidaySettings settings, int mask) {
        for (int i = 0; i < GROUPS.size(); i++) {
            if ((mask & (1 << i)) == 0) continue;
            String group = GROUPS.get(i);
            for (var rule : RULES) if (rule.belongsTo(group)) settings.enabled().add(rule.id());
        }
        if (mask != 0) settings.leads().add(0);
    }
}
