package com.festiva.command.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.ListCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.festiva.command.handler.BirthdayView.*;
import static com.festiva.command.handler.BirthdayView.Screen.*;

@Component
@RequiredArgsConstructor
public class CalendarCommandHandler implements CommandHandler {
    private static final int PAGE_SIZE = 10;
    private static final int PREVIEW_SIZE = 5;
    private final FriendService friends;
    private final UserPreferenceService preferences;
    private final UserDateService dates;
    private final ListCommandHandler list;
    private final UpcomingBirthdaysCommandHandler upcoming;
    private final JubileeCommandHandler jubilees;
    private final BirthdayPeriodListService periods;

    @Override
    public String command() { return "/calendar"; }

    @Override
    public SendMessage handle(Update update) {
        var message = update.getMessage();
        long user = message.getFrom().getId();
        var result = browse(TODAY, user, preferences.getLanguage(user));
        return MessageBuilder.html(message.getChatId(), result.text, result.markup);
    }

    public CallbackResult browse(String data, long user, Lang lang) {
        LocalDate today = dates.todayFor(user);
        BirthdayView view;
        Integer draft = null;
        try {
            String[] parts = data.split(":", -1);
            if (parts.length < 2 || !data.startsWith(PREFIX)) throw new IllegalArgumentException();
            if (parts[1].equals("TODAY") && (parts.length == 2 || parts.length == 3)) {
                view = grid(YearMonth.from(today), parts.length == 2 ? 0 : Integer.parseInt(parts[2]));
            } else {
                view = BirthdayView.parse(parts);
                if (parts.length == 6) {
                    draft = Integer.parseInt(parts[5]);
                    checkMask(draft);
                }
            }
        } catch (DateTimeException | IllegalArgumentException ex) {
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        }
        var all = friends.getFriendsSortedByDayMonth(user);
        var scoped = all.stream().filter(f -> matches(f, today, view)).toList();
        if (draft != null) return view.menu(lang, draft, scoped);
        var selected = scoped.stream().filter(view::includes).toList();
        return switch (view.screen()) {
            case GRID, MONTH, DAY -> render(view, selected, lang);
            case LIST -> {
                boolean byDate = view.value().equals("DATE");
                String text = selected.isEmpty() ? Messages.get(lang, Messages.FILTER_EMPTY)
                        : list.buildText(selected, lang, byDate, view.page(), user);
                yield new CallbackResult(text, list.keyboard(lang, byDate, view.page(), selected.size(), view.mask()));
            }
            case UPCOMING -> {
                var result = upcoming.filteredView(selected, lang, view, today);
                yield new CallbackResult(result.text(), result.markup());
            }
            case JUBILEE -> {
                var result = jubilees.filteredView(selected, lang, view, today);
                yield new CallbackResult(result.text(), result.markup());
            }
            case THIS_MONTH, MISSED -> {
                var result = periods.filteredView(selected, lang, view, today);
                yield new CallbackResult(result.text(), result.markup());
            }
        };
    }

    private boolean matches(Friend friend, LocalDate today, BirthdayView view) {
        return switch (view.screen()) {
            case LIST -> true;
            case UPCOMING -> !friend.nextBirthday(today).isAfter(today.plusDays(Integer.parseInt(view.value())));
            case THIS_MONTH -> friend.getBirthMonth() == today.getMonthValue();
            case MISSED -> friend.nextBirthday(today.minusDays(BirthdayPeriodListService.MISSED_DAYS)).isBefore(today);
            case JUBILEE -> JubileeCommandHandler.isMilestone(friend, today);
            case GRID, MONTH, DAY -> {
                YearMonth month = YearMonth.parse(view.value().substring(0, 7));
                LocalDate occurrence = friend.getBirthMonthDay().atYear(month.getYear());
                yield friend.getBirthMonth() == month.getMonthValue()
                        && (!friend.hasYear() || friend.getBirthYear() <= month.getYear())
                        && (view.screen() != DAY || occurrence.equals(LocalDate.parse(view.value())));
            }
        };
    }

    private static CallbackResult render(BirthdayView view, List<Friend> selected, Lang lang) {
        YearMonth month = YearMonth.parse(view.value().substring(0, 7));
        boolean gridView = view.screen() == GRID;
        String title = view.screen() == DAY
                ? LocalDate.parse(view.value()).format(DateTimeFormatter.ofPattern("d MMMM yyyy", lang.locale()))
                : monthName(month, lang) + " " + month.getYear();
        StringBuilder text = new StringBuilder("📅 <b>").append(title).append("</b>\n")
                .append(Messages.get(lang, Messages.CALENDAR_COUNT, selected.size()));
        var sorted = selected.stream().sorted(Comparator.comparingInt((Friend f) -> observedDay(f, month))
                .thenComparing(Friend::getName)).toList();
        int pages = Math.max(1, Math.ceilDiv(sorted.size(), PAGE_SIZE));
        int page = gridView ? 0 : Math.min(view.page(), pages - 1);
        int from = page * PAGE_SIZE;
        int to = Math.min(from + (gridView ? PREVIEW_SIZE : PAGE_SIZE), sorted.size());
        if (sorted.isEmpty() && view.mask() != 0) text.append("\n").append(Messages.get(lang, Messages.FILTER_EMPTY));
        else if (sorted.isEmpty() && view.screen() == DAY) text.append("\n").append(Messages.get(lang, Messages.CALENDAR_EMPTY));
        if (!sorted.isEmpty()) text.append("\n");
        for (var friend : sorted.subList(from, to)) {
            text.append("\n• ");
            if (view.screen() != DAY) text.append(observedDay(friend, month)).append(" — ");
            text.append(HtmlEscaper.escape(friend.getName()));
            if (!gridView && friend.getRelationship() != null) text.append(" ").append(friend.getRelationship().label(lang));
            if (!gridView && friend.hasYear()) {
                int age = month.getYear() - friend.getBirthYear();
                text.append(" · ").append(Messages.yearsRu(lang, age));
                if (lang == Lang.EN) text.append(" ").append(Messages.get(lang,
                        age == 1 ? Messages.YEARS_OLD_ONE : Messages.YEARS_OLD_MANY));
            }
        }
        var rows = new ArrayList<InlineKeyboardRow>();
        if (gridView) {
            if (to < sorted.size()) text.append("\n").append(Messages.get(lang, Messages.CALENDAR_MORE, sorted.size() - to));
            Set<Integer> marked = sorted.stream().map(f -> observedDay(f, month)).collect(Collectors.toSet());
            addWeeks(rows, month, marked, lang, view.mask());
            var navigation = new InlineKeyboardRow();
            if (month.isAfter(YearMonth.of(1, 1))) navigation.add(button("◀", grid(month.minusMonths(1), view.mask()).data()));
            navigation.add(button(Messages.get(lang, Messages.CALENDAR_TODAY), TODAY + ":" + view.mask()));
            if (month.isBefore(YearMonth.of(9999, 12))) navigation.add(button("▶", grid(month.plusMonths(1), view.mask()).data()));
            rows.add(navigation);
            rows.add(new InlineKeyboardRow(button(Messages.get(lang, Messages.CALENDAR_LIST),
                    new BirthdayView(MONTH, month.toString(), 0, view.mask()).data()), view.filters(lang)));
            rows.add(MessageBuilder.backToMoreRow(lang));
        } else {
            if (pages > 1) {
                text.append("\n\n").append(Messages.get(lang, Messages.LIST_PAGE, page + 1, pages));
                var nav = new InlineKeyboardRow();
                if (page > 0) nav.add(button("◀", view.move(view.value(), page - 1).data()));
                if (page + 1 < pages) nav.add(button("▶", view.move(view.value(), page + 1).data()));
                rows.add(nav);
            }
            rows.add(new InlineKeyboardRow(button(Messages.get(lang, Messages.CALENDAR_BTN),
                    grid(month, view.mask()).data()), view.filters(lang)));
        }
        return new CallbackResult(text.toString(), InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    private static int observedDay(Friend friend, YearMonth month) {
        // MonthDay.atYear follows Festiva's February 28 rule in non-leap years.
        return friend.getBirthMonthDay().atYear(month.getYear()).getDayOfMonth();
    }

    private static String monthName(YearMonth month, Lang lang) {
        String name = month.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, lang.locale());
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static void addWeeks(List<InlineKeyboardRow> rows, YearMonth month, Set<Integer> marked, Lang lang, int mask) {
        InlineKeyboardRow header = new InlineKeyboardRow();
        for (var weekday : DayOfWeek.values()) {
            String label = weekday.getDisplayName(TextStyle.SHORT_STANDALONE, lang.locale());
            header.add(button(Character.toUpperCase(label.charAt(0)) + label.substring(1, 2), IGNORE));
        }
        rows.add(header);
        int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int start = 1 - offset; start <= month.lengthOfMonth(); start += 7) {
            InlineKeyboardRow week = new InlineKeyboardRow();
            for (int day = start; day < start + 7; day++) {
                if (!month.isValidDay(day)) week.add(button("·", IGNORE));
                else week.add(button(day + (marked.contains(day) ? "•" : ""),
                        new BirthdayView(DAY, month.atDay(day).toString(), 0, mask).data()));
            }
            rows.add(week);
        }
    }
}
