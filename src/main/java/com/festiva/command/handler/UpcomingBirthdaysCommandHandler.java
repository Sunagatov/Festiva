package com.festiva.command.handler;

import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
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
import java.time.Month;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class UpcomingBirthdaysCommandHandler implements CommandHandler {

    public static final String UPCOMING_DAYS_PREFIX = "UPCOMING_DAYS_";
    public static final String UPCOMING_PAGE_PREFIX = "UPCOMING_PAGE_";
    private static final int DEFAULT_DAYS = 30;
    private static final int PAGE_SIZE = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final UserDateService userDateService;

    @Override
    public String command() { return "/upcomingbirthdays"; }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        View view = view(userId, lang, DEFAULT_DAYS, 0);
        return MessageBuilder.html(chatId, view.text(), view.markup());
    }

    public String buildText(List<Friend> friends, Lang lang, int daysLimit, long userId) {
        return buildView(friends, lang, daysLimit, userDateService.todayFor(userId), 0, 0).text();
    }

    public View view(long userId, Lang lang, int daysLimit, int requestedPage) {
        return buildView(friendService.getFriends(userId), lang, daysLimit, userDateService.todayFor(userId), requestedPage, 0);
    }

    private View buildView(List<Friend> friends, Lang lang, int daysLimit, LocalDate today, int requestedPage, int mask) {
        return buildView(friends, lang, daysLimit, today, requestedPage, mask, false);
    }

    View buildView(List<Friend> friends, Lang lang, int daysLimit, LocalDate today, int requestedPage, int mask,
                   boolean detailed) {
        record Entry(Friend friend, LocalDate next, long days) {}

        List<Entry> upcoming = friends.stream()
                .map(f -> {
                    LocalDate next = f.nextBirthday(today);
                    return new Entry(f, next, ChronoUnit.DAYS.between(today, next));
                })
                .filter(e -> e.days() >= 0 && e.days() <= daysLimit)
                .sorted(Comparator.comparing(Entry::next))
                .toList();

        int totalPages = Math.ceilDiv(upcoming.size(), PAGE_SIZE);
        int page = Math.max(0, Math.min(requestedPage, totalPages - 1));
        var view = new BirthdayView(BirthdayView.Screen.UPCOMING, String.valueOf(daysLimit), page, mask);
        var controls = MessageBuilder.upcomingMarkup(lang, daysLimit, view);
        if (upcoming.isEmpty()) {
            return new View(Messages.get(lang, Messages.UPCOMING_NONE, daysLimit), view.controls(lang, controls));
        }
        int from = page * PAGE_SIZE;
        List<Entry> pageEntries = upcoming.subList(from, Math.min(from + PAGE_SIZE, upcoming.size()));
        StringBuilder sb = new StringBuilder(Messages.get(lang, Messages.UPCOMING_HEADER) + "\n\n");
        pageEntries.forEach(e -> {
            boolean isToday = e.days() == 0;
            sb.append(isToday ? "🎂 " : "").append("<b>").append(HtmlEscaper.escape(e.friend().getName())).append("</b>")
                    .append(relationshipLabel(lang, e.friend().getRelationship())).append("\n");
            sb.append("↳ ").append(formatDateLabel(e.friend(), lang)).append(" ").append(e.friend().getZodiac()).append("\n");
            if (isToday) {
                sb.append("  ").append(Messages.get(lang, Messages.LIST_DAYS_TODAY));
                if (e.friend().hasYear()) {
                    sb.append(" ").append(Messages.yearsRu(lang, e.friend().getNextAge(today)));
                }
            } else {
                sb.append("  ").append(Messages.get(lang, Messages.LIST_DAYS_LEFT, e.days()));
                if (e.friend().hasYear()) {
                    sb.append(" ").append(Messages.get(lang, Messages.LIST_WILL_TURN, Messages.yearsRu(lang, e.friend().getNextAge(today))));
                }
            }
            sb.append("\n\n");
        });
        if (totalPages > 1) {
            sb.append(Messages.get(lang, Messages.LIST_PAGE, page + 1, totalPages)).append("\n");
        }
        InlineKeyboardMarkup markup = view.paginate(view.controls(lang, controls),
                UPCOMING_PAGE_PREFIX + daysLimit + "_", totalPages);
        if (detailed) return new View(sb.toString(), FriendCards.back(view.data(), lang));
        var pageFriends = pageEntries.stream().map(Entry::friend).toList();
        String text = FriendCards.headline(Messages.get(lang, Messages.UPCOMING_HEADER),
                pageFriends, lang, page, totalPages, sb.toString());
        return new View(text, FriendCards.overview(markup, pageFriends, view.data(), lang));
    }

    private String formatDateLabel(Friend friend, Lang lang) {
        int month = friend.getBirthMonthDay().getMonthValue();
        String rawMonth = Month.of(month).getDisplayName(TextStyle.SHORT, lang.locale());
        String normalizedMonth = rawMonth.replace(".", "");
        String trimmedMonth = normalizedMonth.length() > 3 ? normalizedMonth.substring(0, 3) : normalizedMonth;
        String shortMonth = Character.toUpperCase(trimmedMonth.charAt(0)) + trimmedMonth.substring(1);
        if (friend.hasYear()) {
            return friend.getBirthMonthDay().getDayOfMonth() + " " + shortMonth + " " + friend.getBirthYear();
        }
        return friend.getBirthMonthDay().getDayOfMonth() + " " + shortMonth;
    }

    private String relationshipLabel(Lang lang, Relationship relationship) {
        if (relationship == null) {
            return "";
        }
        String label = relationship.label(lang);
        int firstSpace = label.indexOf(' ');
        if (firstSpace < 0 || firstSpace == label.length() - 1) {
            return " " + label;
        }
        return " " + label.substring(0, firstSpace) + " " + label.substring(firstSpace + 1);
    }

    public record View(String text, InlineKeyboardMarkup markup) {}
}
