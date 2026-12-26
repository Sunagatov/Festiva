package com.festiva.friend.handler;

import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("DatePickerKeyboard")
@SuppressWarnings("unused")
class DatePickerKeyboardTest extends MessagesTestSupport {

    @Test
    void localizedAgesFitTwoColumnsAndCurrentYearIsReachableInEveryCycle() {
        for (var lang : Lang.values()) for (int year = 2026; year < 2034; year++) {
            int offset = DatePickerKeyboard.initialOffset(year);
            for (int page = 0; page < 6; page++) {
                var rows = DatePickerKeyboard.yearKeyboard(offset, lang, year, "NAV:birthday").getKeyboard();
                assertThat(rows.subList(0, 4)).allSatisfy(row -> assertThat(row).hasSize(2));
                if (year == 2026 && page == 0)
                    assertThat(rows.getFirst().getFirst().getText()).isEqualTo(lang == Lang.RU ? "1995 · 31 год" : "1995 · 31 yrs");
                if (offset == 0) {
                    assertThat(rows.get(3).getLast().getCallbackData()).isEqualTo("DATE_YEAR_" + year);
                    break;
                }
                String next = rows.get(4).get(1).getCallbackData();
                offset = Integer.parseInt(next.substring(DatePickerKeyboard.DATE_YEAR_PAGE_PREFIX.length()));
            }
            assertThat(offset).isZero();
        }
    }

    @Test
    @DisplayName("yearKeyboard first button starts at computed start year")
    void yearKeyboard_startsAtExpectedYear() {
        int currentYear = LocalDate.now().getYear();
        int startYear = currentYear - DatePickerKeyboard.initialOffset(java.time.LocalDate.now().getYear()) - 8 + 1;

        InlineKeyboardMarkup markup = DatePickerKeyboard.yearKeyboard(DatePickerKeyboard.initialOffset(java.time.LocalDate.now().getYear()), Lang.EN, currentYear, "NAV:birthday");

        InlineKeyboardButton firstButton = markup.getKeyboard().getFirst().getFirst();
        assertThat(firstButton.getText()).startsWith(String.valueOf(startYear));
        assertThat(firstButton.getCallbackData()).isEqualTo(DatePickerKeyboard.DATE_YEAR_PREFIX + startYear);
    }

    @Test
    void pageTurnsAreReversibleAcrossNewYears() {
        for (var lang : Lang.values()) for (int year = 2026; year <= 2035; year++) {
            int offset = DatePickerKeyboard.initialOffset(year);
            while (offset > 0) {
                var page = DatePickerKeyboard.yearKeyboard(offset, lang, year, "NAV:birthday").getKeyboard();
                String later = page.get(4).getLast().getCallbackData();
                int next = Integer.parseInt(later.substring(DatePickerKeyboard.DATE_YEAR_PAGE_PREFIX.length()));
                var newer = DatePickerKeyboard.yearKeyboard(next, lang, year, "NAV:birthday").getKeyboard();
                assertThat(newer.get(4).getFirst().getCallbackData()).isEqualTo(DatePickerKeyboard.DATE_YEAR_PAGE_PREFIX + offset);
                assertThat(next).isEqualTo(offset - 8);
                offset = next;
            }
        }
    }
}
