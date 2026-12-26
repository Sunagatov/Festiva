package com.festiva.friend.handler;

import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.command.handler.BirthdayView;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class ListCommandHandler implements CommandHandler {

    public static final String LIST_PAGE_PREFIX = "LIST_PAGE_";
    public static final int PAGE_SIZE = 5;

    private final FriendService friendService;
    private final UserPreferenceService userPreferenceService;
    private final UserDateService userDateService;

    @Override
    public String command() { return "/list"; }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        List<Friend> friends = friendService.getFriendsSortedByDayMonth(userId);
        if (friends.isEmpty()) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.FRIENDS_EMPTY), MessageBuilder.emptyStateAddMarkup(lang));
        }
        return MessageBuilder.html(chatId, buildText(friends, lang, true, 0, userId), pageKeyboard(userId, lang, true, 0, friends, 0));
    }

    public String buildText(List<Friend> friends, Lang lang, boolean byDate, int page, long userId) {
        return buildText(friends, lang, byDate, page, userId, false);
    }

    public String buildText(List<Friend> friends, Lang lang, boolean byDate, int page, long userId, boolean detailed) {
        int safePage = clampPage(page, friends.size());
        List<Friend> pageFriends = pageFriends(friends, byDate, safePage);
        int totalPages = totalPages(friends.size());
        if (!detailed && FriendCards.interactive(pageFriends)) {
            return FriendCards.headline(Messages.get(lang, "pick_card"), lang, safePage, totalPages);
        }
        LocalDate today = userDateService.todayFor(userId);
        StringBuilder sb = new StringBuilder(Messages.get(lang, Messages.LIST_HEADER) + "\n\n");

        if (byDate) {
            List<Friend> upcoming = pageFriends.stream()
                    .filter(f -> f.nextBirthday(today).getYear() == today.getYear()).toList();
            List<Friend> celebrated = pageFriends.stream()
                    .filter(f -> f.nextBirthday(today).getYear() > today.getYear()).toList();
            if (!upcoming.isEmpty()) {
                sb.append(Messages.get(lang, Messages.LIST_UPCOMING_HEADER)).append("\n");
                upcoming.forEach(f -> FriendCards.appendDetails(sb, f, today, lang));
            }
            if (!celebrated.isEmpty()) {
                sb.append(Messages.get(lang, Messages.LIST_CELEBRATED_HEADER)).append("\n");
                celebrated.forEach(f -> FriendCards.appendDetails(sb, f, today, lang));
            }
        } else {
            pageFriends.forEach(f -> FriendCards.appendDetails(sb, f, today, lang));
        }

        if (totalPages > 1) {
            sb.append("\n").append(Messages.get(lang, Messages.LIST_PAGE, safePage + 1, totalPages));
        }
        return sb.toString();
    }

    public InlineKeyboardMarkup pageKeyboard(long user, Lang lang, boolean byDate, int page, List<Friend> friends, int mask) {
        int safe = clampPage(page, friends.size());
        var origin = new BirthdayView(BirthdayView.Screen.LIST, byDate ? "DATE" : "NAME", safe, mask);
        var controls = keyboard(lang, byDate, safe, friends.size(), mask);
        var pageFriends = pageFriends(friends, byDate, safe);
        if (!FriendCards.interactive(pageFriends)) return controls;
        var today = userDateService.todayFor(user);
        var rows = new ArrayList<InlineKeyboardRow>();
        for (var friend : pageFriends) {
            boolean namesake = pageFriends.stream().anyMatch(other -> other != friend
                    && other.getBirthMonthDay().equals(friend.getBirthMonthDay())
                    && other.getName().equalsIgnoreCase(friend.getName()));
            rows.add(new InlineKeyboardRow(BirthdayView.button(FriendCards.listLabel(friend, lang, today, namesake),
                    FriendCards.open(friend, origin.data()))));
        }
        rows.add(new InlineKeyboardRow(BirthdayView.button(Messages.get(lang, "card_details"), "FD:" + origin.data())));
        rows.addAll(controls.getKeyboard());
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public InlineKeyboardMarkup keyboard(Lang lang, boolean byDate, int page, int total) {
        return keyboard(lang, byDate, page, total, 0);
    }

    public InlineKeyboardMarkup keyboard(Lang lang, boolean byDate, int page, int total, int mask) {
        int safePage = clampPage(page, total);
        var view = new BirthdayView(BirthdayView.Screen.LIST, byDate ? "DATE" : "NAME", safePage, mask);
        List<InlineKeyboardRow> rows = new ArrayList<>();
        String next = byDate ? "NAME" : "DATE";
        rows.add(new InlineKeyboardRow(BirthdayView.button(Messages.get(lang, byDate ? "list_by_name" : "list_by_date"),
                mask == 0 ? "LIST_SORT_" + next + "_" + safePage : view.move(next, safePage).data())));
        int totalPages = totalPages(total);
        if (totalPages > 1) {
            InlineKeyboardRow nav = new InlineKeyboardRow();
            String mode = byDate ? "DATE" : "NAME";
            if (safePage > 0)
                nav.add(InlineKeyboardButton.builder().text(Messages.get(lang, "list_previous")).callbackData(mask == 0 ? LIST_PAGE_PREFIX + mode + "_" + (safePage - 1) : view.move(mode, safePage - 1).data()).build());
            if (safePage < totalPages - 1)
                nav.add(InlineKeyboardButton.builder().text(Messages.get(lang, "list_next")).callbackData(mask == 0 ? LIST_PAGE_PREFIX + mode + "_" + (safePage + 1) : view.move(mode, safePage + 1).data()).build());
            rows.addFirst(nav);
        }
        rows.add(rows.size() - 1, new InlineKeyboardRow(
                BirthdayView.button(Messages.get(lang, Messages.MORE_SEARCH_BTN), MoreCommandHandler.CALLBACK_SEARCH),
                view.filters(lang)));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private List<Friend> pageFriends(List<Friend> friends, boolean byDate, int page) {
        var sorted = byDate ? friends : friends.stream()
                .sorted(Comparator.comparing(f -> Friend.normalizeName(f.getName()))).toList();
        int from = page * PAGE_SIZE;
        return sorted.subList(from, Math.min(from + PAGE_SIZE, sorted.size()));
    }

    private int totalPages(int total) {
        return Math.ceilDiv(total, PAGE_SIZE);
    }

    private int clampPage(int page, int total) {
        int totalPages = Math.max(1, totalPages(total));
        return Math.max(0, Math.min(page, totalPages - 1));
    }
}
