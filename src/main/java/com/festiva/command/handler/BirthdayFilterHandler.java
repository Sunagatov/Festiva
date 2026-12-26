package com.festiva.command.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.api.FriendCallbackService;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.FriendCards;
import com.festiva.friend.handler.ListCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.api.UserDateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;

@Component
@RequiredArgsConstructor
public class BirthdayFilterHandler {
    private final FriendService friends;
    private final UserDateService dates;
    private final ListCommandHandler list;
    private final UpcomingBirthdaysCommandHandler upcoming;
    private final JubileeCommandHandler jubilees;
    private final BirthdayPeriodListService periods;

    public CallbackResult browse(String data, long user, Lang lang) {
        boolean detailed = data.startsWith("FD:");
        if (detailed) data = data.substring(3);
        LocalDate today = dates.todayFor(user);
        BirthdayView view;
        Integer draft = null;
        try {
            String[] parts = data.split(":", -1);
            if (!data.startsWith(BirthdayView.PREFIX)) throw new IllegalArgumentException();
            view = BirthdayView.parse(parts);
            if (parts.length == 6) {
                draft = Integer.parseInt(parts[5]);
                BirthdayView.checkMask(draft);
            }
        } catch (DateTimeException | IllegalArgumentException ex) {
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        }
        var all = friends.getFriendsSortedByDayMonth(user);
        var scoped = all.stream().filter(f -> matches(f, today, view)).toList();
        if (draft != null) return view.menu(lang, draft, scoped);
        var selected = scoped.stream().filter(view::includes).toList();
        return switch (view.screen()) {
            case MONTH -> FriendCallbackService.monthResults(selected, lang, today, view);
            case LIST -> {
                if (detailed && !selected.isEmpty()) yield new CallbackResult(
                        list.buildText(selected, lang, view.value().equals("DATE"), view.page(), user, true),
                        FriendCards.back(view.data(), lang));
                boolean byDate = view.value().equals("DATE");
                String text = selected.isEmpty() ? Messages.get(lang, Messages.FILTER_EMPTY)
                        : list.buildText(selected, lang, byDate, view.page(), user);
                yield new CallbackResult(text, list.pageKeyboard(user, lang, byDate, view.page(), selected, view.mask()));
            }
            case UPCOMING -> {
                var result = upcoming.buildView(selected, lang, Integer.parseInt(view.value()), today,
                        view.page(), view.mask(), detailed);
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
            case MONTH -> friend.getBirthMonth() == YearMonth.parse(view.value()).getMonthValue();
        };
    }
}
