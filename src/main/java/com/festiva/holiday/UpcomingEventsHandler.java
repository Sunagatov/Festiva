package com.festiva.holiday;

import com.festiva.bot.CallbackResult;
import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.command.Navigation;
import com.festiva.command.handler.BirthdayView;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.handler.FriendCards;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.i18n.Messages.get;

@Component
@RequiredArgsConstructor
public class UpcomingEventsHandler implements CommandHandler {
    private static final int PAGE_SIZE = 5;
    private static final Pattern PAGE = Pattern.compile("UP:(0|7|30):(all|birthdays|other):([0-9]{1,4})");
    private final FriendService friends;
    private final UserPreferenceService preferences;
    private final UserDateService dates;

    private record Entry(LocalDate date, String title, String action) {}

    @Override public String command() { return "/upcoming"; }

    @Override public SendMessage handle(Update update) {
        var message = update.getMessage();
        long user = message.getFrom().getId();
        var result = timeline(user, preferences.getLanguage(user), 30, "all", 0);
        return MessageBuilder.html(message.getChatId(), result.text, result.markup);
    }

    public static boolean isPage(String data) {
        return PAGE.matcher(data).matches();
    }

    public CallbackResult browse(String data, long user, Lang lang) {
        var page = PAGE.matcher(data);
        if (!page.matches()) return new CallbackResult(get(lang, Messages.SESSION_EXPIRED), null);
        return timeline(user, lang, Integer.parseInt(page.group(1)), page.group(2), Integer.parseInt(page.group(3)));
    }

    private CallbackResult timeline(long user, Lang lang, int days, String kind, int requested) {
        LocalDate today = dates.todayFor(user);
        LocalDate end = today.plusDays(days);
        var entries = new ArrayList<Entry>();
        boolean incomplete = false;
        if (!kind.equals("other")) {
            for (var friend : friends.getFriends(user)) {
                LocalDate date;
                try {
                    date = friend.nextBirthday(today);
                } catch (IllegalArgumentException invalidDate) {
                    incomplete = true;
                    continue;
                }
                if (date.isAfter(end)) continue;
                String title = "🎂 " + friend.getName().replaceAll("\\s+", " ");
                if (friend.hasYear()) title += "  " + get(lang, "up_turns", friend.getNextAge(today));
                String action = FriendCards.selectable(friend) ? "FC:open:" + friend.getId() : null;
                entries.add(new Entry(date, title, action));
            }
        }
        if (!kind.equals("birthdays")) {
            var selection = preferences.holidays(user).upcoming(today, lang);
            incomplete |= selection.invalidCount() > 0;
            for (var event : selection.events()) {
                if (!event.date().isAfter(end)) entries.add(new Entry(event.date(), event.title(), "H:view:" + event.id()));
            }
        }
        entries.sort(Comparator.comparing(Entry::date).thenComparing(Entry::title));
        int pages = Math.max(1, Math.ceilDiv(entries.size(), PAGE_SIZE));
        int page = Math.min(pages - 1, requested);
        String prefix = "UP:" + days + ":" + kind + ":";
        var rows = new ArrayList<InlineKeyboardRow>();
        var format = DateTimeFormatter.ofPattern("dd.MM", lang.locale());
        for (var item : entries.stream().skip((long) page * PAGE_SIZE).limit(PAGE_SIZE).toList()) {
            String label = item.date().format(format) + "  " + item.title();
            String target = item.action() == null ? BirthdayView.IGNORE : item.action() + ":" + prefix + page;
            rows.add(new InlineKeyboardRow(button(label, target)));
        }
        var periods = new InlineKeyboardRow();
        for (int period : List.of(0, 7, 30)) {
            periods.add(button((period == days ? "✅ " : "") + get(lang, "up_period_" + period),
                    "UP:" + period + ":" + kind + ":0"));
        }
        rows.add(periods);
        var kinds = new InlineKeyboardRow();
        for (String type : List.of("all", "birthdays", "other")) {
            kinds.add(button((type.equals(kind) ? "✅ " : "") + get(lang, "up_" + type),
                    "UP:" + days + ":" + type + ":0"));
        }
        rows.add(kinds);
        if (pages > 1) {
            var nav = new InlineKeyboardRow();
            if (page > 0) nav.add(button("◀", prefix + (page - 1)));
            nav.add(button((page + 1) + "/" + pages, BirthdayView.IGNORE));
            if (page + 1 < pages) nav.add(button("▶", prefix + (page + 1)));
            rows.add(nav);
        }
        rows.add(Navigation.back(lang, "NAV:home"));
        String title = get(lang, "up_title");
        if (incomplete) title += "\n" + get(lang, "holiday_incomplete");
        else if (entries.isEmpty()) title += "\n" + get(lang, "up_empty");
        return new CallbackResult(title, InlineKeyboardMarkup.builder().keyboard(rows).build());
    }
}
