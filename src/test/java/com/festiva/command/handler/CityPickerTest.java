package com.festiva.command.handler;

import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CityPickerTest extends MessagesTestSupport {
    @ParameterizedTest @EnumSource(Lang.class)
    void everyCityIsReachableAndLocalized(Lang lang) {
        var ids = new HashSet<String>();
        for (var region : List.of("RUSSIA", "EUROPE", "ASIA", "AMERICAS", "AFRICA", "PACIFIC", "UTC")) {
            int page = 0;
            while (true) {
                var screen = CityPicker.region(region + ":" + page, "Europe/Samara", lang);
                if (screen.markup == null) break;
                var rows = screen.markup.getKeyboard();
                assertThat(rows.getLast().getFirst().getCallbackData()).isEqualTo("NAV:zone");
                int count = 0;
                for (var row : rows) for (var button : row) {
                    String action = button.getCallbackData();
                    assertThat(action.length()).isLessThanOrEqualTo(64);
                    if (!action.startsWith("SETTINGS_TZ_") || action.startsWith("SETTINGS_TZ_REGION_")) continue;
                    String id = action.substring("SETTINGS_TZ_".length());
                    assertThat(ids.add(id)).isTrue();
                    assertThat(button.getText()).matches(".+ · [0-9]{2}:[0-9]{2}");
                    assertThat(CityPicker.confirmation(id, lang, 8)).contains("08:00");
                    count++;
                }
                assertThat(count).isBetween(1, 6);
                page++;
            }
            if (region.equals("RUSSIA")) assertThat(ids).hasSize(11);
        }
        assertThat(ids).hasSize(79);
        for (String city : List.of("Самара", "Тольятти", "Togliatti", "Tolyatti")) {
            var choice = CityPicker.search(city, "Europe/Samara", lang).markup.getKeyboard().getFirst().getFirst();
            assertThat(choice.getCallbackData()).isEqualTo("SETTINGS_TZ_Europe/Samara");
            assertThat(choice.getText()).startsWith("✅ 🇷🇺").contains(lang == Lang.RU ? "Тольятти" : "Tolyatti");
        }
        assertThat(CityPicker.region("RUSSIA:-1", "UTC", lang).markup).isNull();
        assertThat(CityPicker.search("<bad>", "UTC", lang).text).doesNotContain("<bad>");
    }

    @Test void clocksUseActualOffsetsAcrossTheSpringTransition() {
        Instant change = Instant.parse("2027-03-28T01:00:00Z");
        assertThat(CityPicker.localTime("Europe/London", change.minusSeconds(1))).isEqualTo("00:59");
        assertThat(CityPicker.localTime("Europe/London", change)).isEqualTo("02:00");
        assertThat(CityPicker.localTime("Europe/Samara", change)).isEqualTo("05:00");
        assertThat(CityPicker.localTime("Asia/Kathmandu", change)).isEqualTo("06:45");
    }
}
