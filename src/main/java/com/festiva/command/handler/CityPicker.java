package com.festiva.command.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.Navigation;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.command.handler.SettingsCommandHandler.*;

public final class CityPicker {
    private CityPicker() {}
    private static final int PAGE_SIZE = 6;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

    private record City(String id, String flag, String en, String ru) {
        String name(Lang lang) { return flag + " " + (lang == Lang.RU ? ru : en); }

        boolean matches(String query) {
            return normalize(en + " " + ru + " " + id.substring(id.lastIndexOf('/') + 1)).contains(query);
        }
    }

    private record Region(String key, String labelEn, String labelRu, List<City> cities) {}

    private static final Map<String, Region> TIMEZONE_REGIONS = new LinkedHashMap<>();
    static {
        TIMEZONE_REGIONS.put("RUSSIA", new Region("RUSSIA", "🇷🇺 Russia", "🇷🇺 Россия", List.of(
                new City("Europe/Kaliningrad", "🇷🇺", "Kaliningrad", "Калининград"),
                new City("Europe/Moscow", "🇷🇺", "Moscow / St Petersburg", "Москва / Петербург"),
                new City("Europe/Samara", "🇷🇺", "Samara / Tolyatti", "Самара / Тольятти"),
                new City("Asia/Yekaterinburg", "🇷🇺", "Yekaterinburg / Ufa", "Екатеринбург / Уфа"),
                new City("Asia/Omsk", "🇷🇺", "Omsk", "Омск"),
                new City("Asia/Krasnoyarsk", "🇷🇺", "Krasnoyarsk", "Красноярск"),
                new City("Asia/Irkutsk", "🇷🇺", "Irkutsk", "Иркутск"),
                new City("Asia/Yakutsk", "🇷🇺", "Yakutsk", "Якутск"),
                new City("Asia/Vladivostok", "🇷🇺", "Vladivostok", "Владивосток"),
                new City("Asia/Magadan", "🇷🇺", "Magadan", "Магадан"),
                new City("Asia/Kamchatka", "🇷🇺", "Kamchatka", "Камчатка")
        )));
        TIMEZONE_REGIONS.put(REGION_EUROPE, new Region(
                REGION_EUROPE, "\uD83C\uDF0D Europe", "\uD83C\uDF0D Европа", List.of(
                new City("Europe/London", "🇬🇧", "London", "Лондон"),
                new City("Europe/Paris", "🇫🇷", "Paris", "Париж"),
                new City("Europe/Berlin", "🇩🇪", "Berlin", "Берлин"),
                new City("Europe/Rome", "🇮🇹", "Rome", "Рим"),
                new City("Europe/Madrid", "🇪🇸", "Madrid", "Мадрид"),
                new City("Europe/Amsterdam", "🇳🇱", "Amsterdam", "Амстердам"),
                new City("Europe/Brussels", "🇧🇪", "Brussels", "Брюссель"),
                new City("Europe/Vienna", "🇦🇹", "Vienna", "Вена"),
                new City("Europe/Warsaw", "🇵🇱", "Warsaw", "Варшава"),
                new City("Europe/Prague", "🇨🇿", "Prague", "Прага"),
                new City("Europe/Athens", "🇬🇷", "Athens", "Афины"),
                new City("Europe/Bucharest", "🇷🇴", "Bucharest", "Бухарест"),
                new City("Europe/Helsinki", "🇫🇮", "Helsinki", "Хельсинки"),
                new City("Europe/Istanbul", "🇹🇷", "Istanbul", "Стамбул"),
                new City("Europe/Kyiv", "🇺🇦", "Kyiv", "Киев"),
                new City("Europe/Minsk", "🇧🇾", "Minsk", "Минск")
        )));
        TIMEZONE_REGIONS.put(REGION_ASIA, new Region(
                REGION_ASIA, "\uD83C\uDF0F Asia", "\uD83C\uDF0F Азия", List.of(
                new City("Asia/Dubai", "🇦🇪", "Dubai", "Дубай"),
                new City("Asia/Riyadh", "🇸🇦", "Riyadh", "Эр-Рияд"),
                new City("Asia/Tehran", "🇮🇷", "Tehran", "Тегеран"),
                new City("Asia/Baku", "🇦🇿", "Baku", "Баку"),
                new City("Asia/Yerevan", "🇦🇲", "Yerevan", "Ереван"),
                new City("Asia/Tbilisi", "🇬🇪", "Tbilisi", "Тбилиси"),
                new City("Asia/Kabul", "🇦🇫", "Kabul", "Кабул"),
                new City("Asia/Karachi", "🇵🇰", "Karachi", "Карачи"),
                new City("Asia/Kolkata", "🇮🇳", "Delhi/Mumbai", "Дели/Мумбаи"),
                new City("Asia/Kathmandu", "🇳🇵", "Kathmandu", "Катманду"),
                new City("Asia/Dhaka", "🇧🇩", "Dhaka", "Дакка"),
                new City("Asia/Almaty", "🇰🇿", "Almaty", "Алматы"),
                new City("Asia/Tashkent", "🇺🇿", "Tashkent", "Ташкент"),
                new City("Asia/Bishkek", "🇰🇬", "Bishkek", "Бишкек"),
                new City("Asia/Yangon", "🇲🇲", "Yangon", "Янгон"),
                new City("Asia/Bangkok", "🇹🇭", "Bangkok", "Бангкок"),
                new City("Asia/Jakarta", "🇮🇩", "Jakarta", "Джакарта"),
                new City("Asia/Singapore", "🇸🇬", "Singapore", "Сингапур"),
                new City("Asia/Hong_Kong", "🇭🇰", "Hong Kong", "Гонконг"),
                new City("Asia/Shanghai", "🇨🇳", "Beijing/Shanghai", "Пекин/Шанхай"),
                new City("Asia/Taipei", "🇹🇼", "Taipei", "Тайбэй"),
                new City("Asia/Tokyo", "🇯🇵", "Tokyo", "Токио"),
                new City("Asia/Seoul", "🇰🇷", "Seoul", "Сеул")
        )));
        TIMEZONE_REGIONS.put(REGION_AMERICAS, new Region(
                REGION_AMERICAS, "\uD83C\uDF0E Americas", "\uD83C\uDF0E Америка", List.of(
                new City("America/New_York", "🇺🇸", "New York", "Нью-Йорк"),
                new City("America/Chicago", "🇺🇸", "Chicago", "Чикаго"),
                new City("America/Denver", "🇺🇸", "Denver", "Денвер"),
                new City("America/Phoenix", "🇺🇸", "Phoenix", "Финикс"),
                new City("America/Los_Angeles", "🇺🇸", "Los Angeles", "Лос-Анджелес"),
                new City("America/Anchorage", "🇺🇸", "Anchorage", "Анкоридж"),
                new City("Pacific/Honolulu", "🇺🇸", "Honolulu", "Гонолулу"),
                new City("America/Toronto", "🇨🇦", "Toronto", "Торонто"),
                new City("America/Vancouver", "🇨🇦", "Vancouver", "Ванкувер"),
                new City("America/Mexico_City", "🇲🇽", "Mexico City", "Мехико"),
                new City("America/Bogota", "🇨🇴", "Bogota", "Богота"),
                new City("America/Lima", "🇵🇪", "Lima", "Лима"),
                new City("America/Caracas", "🇻🇪", "Caracas", "Каракас"),
                new City("America/Santiago", "🇨🇱", "Santiago", "Сантьяго"),
                new City("America/Buenos_Aires", "🇦🇷", "Buenos Aires", "Буэнос-Айрес"),
                new City("America/Sao_Paulo", "🇧🇷", "Sao Paulo", "Сан-Паулу")
        )));
        TIMEZONE_REGIONS.put(REGION_AFRICA, new Region(
                REGION_AFRICA, "\uD83C\uDF0D Africa", "\uD83C\uDF0D Африка", List.of(
                new City("Africa/Cairo", "🇪🇬", "Cairo", "Каир"),
                new City("Africa/Johannesburg", "🇿🇦", "Johannesburg", "Йоханнесбург"),
                new City("Africa/Lagos", "🇳🇬", "Lagos", "Лагос"),
                new City("Africa/Nairobi", "🇰🇪", "Nairobi", "Найроби")
        )));
        TIMEZONE_REGIONS.put(REGION_PACIFIC, new Region(
                REGION_PACIFIC, "\uD83C\uDF10 Pacific", "\uD83C\uDF10 Тихий океан", List.of(
                new City("Australia/Perth", "🇦🇺", "Perth", "Перт"),
                new City("Australia/Darwin", "🇦🇺", "Darwin", "Дарвин"),
                new City("Australia/Adelaide", "🇦🇺", "Adelaide", "Аделаида"),
                new City("Australia/Brisbane", "🇦🇺", "Brisbane", "Брисбен"),
                new City("Australia/Sydney", "🇦🇺", "Sydney", "Сидней"),
                new City("Australia/Melbourne", "🇦🇺", "Melbourne", "Мельбурн"),
                new City("Pacific/Auckland", "🇳🇿", "Auckland", "Окленд"),
                new City("Pacific/Fiji", "🇫🇯", "Fiji", "Сува")
        )));
        TIMEZONE_REGIONS.put(REGION_UTC, new Region(
                REGION_UTC, "UTC", "UTC", List.of(
                new City("UTC", "🌐", "UTC", "UTC")
        )));
    }


    private static final List<City> CITIES = TIMEZONE_REGIONS.values().stream().flatMap(r -> r.cities.stream()).toList();

    public static InlineKeyboardMarkup regions(Lang lang) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (var region : TIMEZONE_REGIONS.values()) {
            String name = lang == Lang.RU ? region.labelRu : region.labelEn;
            rows.add(new InlineKeyboardRow(button(name, SETTINGS_TZ_REGION_PREFIX + region.key)));
        }
        rows.add(Navigation.row(lang, "zone_search", "NAV:city"));
        rows.add(Navigation.back(lang, MoreCommandHandler.CALLBACK_SETTINGS));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static CallbackResult region(String route, String active, Lang lang) {
        String[] parts = route.split(":", -1);
        Region region = TIMEZONE_REGIONS.get(parts[0]);
        if (region == null || parts.length > 2 || (parts.length == 2 && !parts[1].matches("[0-9]")))
            return expired(lang);
        int page = parts.length == 1 ? 0 : Integer.parseInt(parts[1]);
        if (page * PAGE_SIZE >= region.cities.size()) return expired(lang);
        return choices(region.cities, region.key, page, active, lang, Instant.now());
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replace('ё','е').replaceAll("[ _./–-]", "")
                .replace("togliatti", "tolyatti").replace("toliatti", "tolyatti")
                .replace("санктпетербург", "петербург").replace("saintpetersburg", "stpetersburg");
    }

    static CallbackResult search(String text, String active, Lang lang) {
        String query = normalize(text.strip());
        var matches = CITIES.stream().filter(c -> c.matches(query)).toList();
        if (query.isBlank() || matches.isEmpty() || matches.size() > PAGE_SIZE)
            return new CallbackResult(Messages.get(lang, matches.size() > PAGE_SIZE ? "zone_refine" : "zone_missing"),
                    Navigation.backMarkup(lang, "NAV:zone"));
        return choices(matches, null, 0, active, lang, Instant.now());
    }

    private static CallbackResult choices(List<City> cities, String key, int page, String active, Lang lang, Instant now) {
        var rows = new ArrayList<InlineKeyboardRow>();
        int pages = Math.ceilDiv(cities.size(), PAGE_SIZE);
        for (var city : cities.subList(page * PAGE_SIZE, Math.min((page + 1) * PAGE_SIZE, cities.size()))) {
            String label = (city.id.equals(active) ? "✅ " : "") + city.name(lang) + " · " + localTime(city.id, now);
            rows.add(new InlineKeyboardRow(button(label, SETTINGS_TZ_PREFIX + city.id)));
        }
        if (pages > 1) {
            var nav = new InlineKeyboardRow();
            String prefix = SETTINGS_TZ_REGION_PREFIX + key + ":";
            if (page > 0) nav.add(button("◀", prefix + (page - 1)));
            nav.add(button((page + 1) + "/" + pages, BirthdayView.IGNORE));
            if (page + 1 < pages) nav.add(button("▶", prefix + (page + 1)));
            rows.add(nav);
        }
        rows.add(Navigation.back(lang, key == null ? "NAV:city" : "NAV:zone"));
        return new CallbackResult(Messages.get(lang, "zone_cities"), InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    static String localTime(String id, Instant now) {
        return CLOCK.format(now.atZone(ZoneId.of(id)));
    }

    public static String confirmation(String id, Lang lang, int hour) {
        for (City city : CITIES) if (city.id.equals(id))
            return Messages.get(lang, Messages.SETTINGS_TZ_SET, id) + "\n"
                    + Messages.get(lang, "zone_now", city.name(lang), localTime(id, Instant.now()), hour);
        return null;
    }

    private static CallbackResult expired(Lang lang) {
        return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
    }
}
