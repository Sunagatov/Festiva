package com.festiva.friend.handler;

import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;

public final class DatePickerKeyboard {

    public static final String DATE_YEAR_PREFIX = "DATE_YEAR_";
    public static final String DATE_MONTH_PREFIX = "DATE_MONTH_";
    public static final String DATE_DAY_PREFIX = "DATE_DAY_";
    public static final String DATE_YEAR_PAGE_PREFIX = "DATE_YEAR_PAGE_";
    public static final String DATE_SKIP_YEAR = "DATE_SKIP_YEAR";

    private static final int YEARS_PER_PAGE = 8;
    static int initialOffset(int currentYear) {
        // Anchor the newest page at the current year. Open the full page containing 1995.
        return Math.max(0, currentYear - 1995) / YEARS_PER_PAGE * YEARS_PER_PAGE;
    }

    public static final String DATE_BACK_TO_YEAR = "DATE_BACK_YEAR";
    public static final String DATE_BACK_TO_MONTH = "DATE_BACK_MONTH";

    private DatePickerKeyboard() {}

    static InlineKeyboardMarkup yearKeyboard(int pageOffset, Lang lang, int currentYear, String back) {
        int startYear = currentYear - pageOffset - YEARS_PER_PAGE + 1;
        List<InlineKeyboardRow> rows = new ArrayList<>();

        for (int i = 0; i < YEARS_PER_PAGE; i += 2) {
            InlineKeyboardRow row = new InlineKeyboardRow();
            for (int j = 0; j < 2; j++) {
                int year = startYear + i + j;
                int age = currentYear - year;
                String label = lang == Lang.RU ? Messages.yearsRu(lang, age) : age + (age == 1 ? " yr" : " yrs");
                row.add(btn(year + " · " + label, DATE_YEAR_PREFIX + year));
            }
            rows.add(row);
        }

        InlineKeyboardRow nav = new InlineKeyboardRow();
        if (startYear > YEARS_PER_PAGE) nav.add(btn(Messages.get(lang, Messages.DATE_YEAR_EARLIER), DATE_YEAR_PAGE_PREFIX + (pageOffset + YEARS_PER_PAGE)));
        if (pageOffset > 0) {
            nav.add(btn(Messages.get(lang, Messages.DATE_YEAR_LATER), DATE_YEAR_PAGE_PREFIX + Math.max(0, pageOffset - YEARS_PER_PAGE)));
        }
        rows.add(nav);

        rows.add(new InlineKeyboardRow(btn(
                Messages.get(lang, Messages.DATE_SKIP_YEAR),
                DATE_SKIP_YEAR)));
        rows.add(new InlineKeyboardRow(btn(Messages.get(lang, Messages.DATE_PICK_BACK), back)));

        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static InlineKeyboardMarkup monthKeyboard(Lang lang, int yearPageOffset) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (int m = 1; m <= 12; m += 4) {
            InlineKeyboardRow row = new InlineKeyboardRow();
            for (int col = 0; col < 4 && m + col <= 12; col++) {
                int month = m + col;
                String raw = Month.of(month).getDisplayName(TextStyle.SHORT, lang.locale());
                String label = Character.toUpperCase(raw.charAt(0)) + raw.substring(1).replace(".", "");
                row.add(btn(label, DATE_MONTH_PREFIX + month));
            }
            rows.add(row);
        }
        rows.add(new InlineKeyboardRow(btn(
                Messages.get(lang, Messages.DATE_PICK_BACK),
                DATE_BACK_TO_YEAR + "_" + yearPageOffset)));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static InlineKeyboardMarkup dayKeyboard(int year, int month, Lang lang) {
        int effectiveYear = year > 0 ? year : 2000;
        int daysInMonth = YearMonth.of(effectiveYear, month).lengthOfMonth();
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (int d = 1; d <= daysInMonth; d += 7) {
            InlineKeyboardRow row = new InlineKeyboardRow();
            for (int col = 0; col < 7 && d + col <= daysInMonth; col++) {
                int day = d + col;
                row.add(btn(String.valueOf(day), DATE_DAY_PREFIX + day));
            }
            rows.add(row);
        }
        rows.add(new InlineKeyboardRow(btn(
                Messages.get(lang, Messages.DATE_PICK_BACK),
                DATE_BACK_TO_MONTH)));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private static InlineKeyboardButton btn(String text, String data) {
        return InlineKeyboardButton.builder().text(text).callbackData(data).build();
    }
}
