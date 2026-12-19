package com.festiva.command.handler;

import com.festiva.command.Navigation;
import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.FriendCards;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class JubileeCommandHandler implements CommandHandler {

    public static final String JUBILEE_PAGE_PREFIX = "JUBILEE_PAGE_";
    private static final int PAGE_SIZE = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final UserDateService userDateService;

    @Override
    public String command() {
        return "/jubilee";
    }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        List<Friend> friends = friendService.getFriends(userId);
        if (friends.isEmpty()) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.FRIENDS_EMPTY),
                    MessageBuilder.withBack(lang, MessageBuilder.emptyStateAddMarkup(lang), "NAV:events"));
        }
        View view = view(userId, lang, 0);
        return MessageBuilder.html(chatId, view.text(), view.markup());
    }

    private static String milestoneEmoji(int age) {
        if (age >= 75) return "💎";
        if (age >= 60) return "🏆";
        if (age >= 50) return "🥇";
        return "🎉";
    }

    public View view(long userId, Lang lang, int requestedPage) {
        return build(friendService.getFriends(userId), lang, requestedPage, userDateService.todayFor(userId), 0);
    }

    static boolean isMilestone(Friend friend, LocalDate today) {
        if (!friend.hasYear()) return false;
        int age = friend.getNextAge(today);
        return age > 0 && age % FriendService.JUBILEE_INTERVAL == 0;
    }

    View filteredView(List<Friend> selected, Lang lang, BirthdayView view, LocalDate today) {
        return build(selected, lang, view.page(), today, view.mask());
    }

    private View build(List<Friend> all, Lang lang, int requestedPage, LocalDate today, int mask) {
        List<Friend> jubilee = all.stream()
                .filter(f -> isMilestone(f, today))
                .sorted(Comparator.comparing(friend -> friend.nextBirthday(today)))
                .toList();
        int totalPages = Math.ceilDiv(jubilee.size(), PAGE_SIZE);
        int page = Math.max(0, Math.min(requestedPage, totalPages - 1));
        var view = new BirthdayView(BirthdayView.Screen.JUBILEE, "-", page, mask);
        var controls = view.controls(lang, Navigation.backMarkup(lang, "NAV:events"));
        if (jubilee.isEmpty()) {
            return new View(Messages.get(lang, Messages.JUBILEE_NONE), controls);
        }
        int from = page * PAGE_SIZE;
        List<Friend> pageFriends = jubilee.subList(from, Math.min(from + PAGE_SIZE, jubilee.size()));
        StringBuilder sb = new StringBuilder(Messages.get(lang, Messages.JUBILEE_HEADER) + "\n\n");
        pageFriends.forEach(f -> {
            LocalDate next = f.nextBirthday(today);
            long days = ChronoUnit.DAYS.between(today, next);
            int age = f.getNextAge(today);

            sb.append(milestoneEmoji(age)).append(" <b>")
              .append(String.format("%02d.%02d", next.getDayOfMonth(), next.getMonthValue()))
              .append("</b>  →  <i>").append(HtmlEscaper.escape(f.getName())).append("</i>  —  ")
              .append(Messages.get(lang, Messages.JUBILEE_TURNS, Messages.yearsRu(lang, age)));

            if (days == 0) {
                sb.append("  ").append(Messages.get(lang, Messages.JUBILEE_DAYS_TODAY));
            } else {
                sb.append("  ").append(Messages.get(lang, Messages.JUBILEE_DAYS_LEFT, days));
            }
            sb.append("\n");
        });
        if (totalPages > 1) {
            sb.append(Messages.get(lang, Messages.LIST_PAGE, page + 1, totalPages)).append("\n");
        }
        InlineKeyboardMarkup markup = view.paginate(controls, JUBILEE_PAGE_PREFIX, totalPages);
        return new View(sb.toString(), FriendCards.buttons(markup, pageFriends, view.data()));
    }

    public record View(String text, InlineKeyboardMarkup markup) {}
}
