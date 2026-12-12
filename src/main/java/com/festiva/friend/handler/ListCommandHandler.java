package com.festiva.friend.handler;

import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.command.handler.BirthdayView;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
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
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class ListCommandHandler implements CommandHandler {

    public static final String LIST_PAGE_PREFIX = "LIST_PAGE_";
    public static final int PAGE_SIZE = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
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
        return MessageBuilder.html(chatId, buildText(friends, lang, true, 0, userId), pageKeyboard(lang, true, 0, friends, 0));
    }

    public String buildText(List<Friend> friends, Lang lang, boolean byDate, int page, long userId) {
        return buildText(friends, lang, byDate, page, userId, false);
    }

    public String buildText(List<Friend> friends, Lang lang, boolean byDate, int page, long userId, boolean detailed) {
        LocalDate today = userDateService.todayFor(userId);
        List<Friend> sorted = byDate ? friends
                : friends.stream().sorted(Comparator.comparing(f -> f.getName().toLowerCase(java.util.Locale.ROOT))).toList();

        int safePage = clampPage(page, sorted.size());
        List<Friend> pageFriends = paginate(sorted, safePage);
        StringBuilder sb = new StringBuilder(Messages.get(lang, Messages.LIST_HEADER) + "\n\n");

        if (byDate) {
            List<Friend> upcoming = pageFriends.stream()
                    .filter(f -> f.nextBirthday(today).getYear() == today.getYear()).toList();
            List<Friend> celebrated = pageFriends.stream()
                    .filter(f -> f.nextBirthday(today).getYear() > today.getYear()).toList();
            if (!upcoming.isEmpty()) {
                sb.append(Messages.get(lang, Messages.LIST_UPCOMING_HEADER)).append("\n");
                upcoming.forEach(f -> appendFriend(sb, f, today, lang));
            }
            if (!celebrated.isEmpty()) {
                sb.append(Messages.get(lang, Messages.LIST_CELEBRATED_HEADER)).append("\n");
                celebrated.forEach(f -> appendFriend(sb, f, today, lang));
            }
        } else {
            pageFriends.forEach(f -> appendFriend(sb, f, today, lang));
        }

        int totalPages = totalPages(sorted.size());
        if (totalPages > 1) {
            sb.append("\n").append(Messages.get(lang, Messages.LIST_PAGE, safePage + 1, totalPages));
        }
        return detailed ? sb.toString() : FriendCards.headline(Messages.get(lang, Messages.LIST_HEADER), pageFriends, lang, safePage, totalPages, sb.toString());
    }

    public InlineKeyboardMarkup pageKeyboard(Lang lang, boolean byDate, int page, List<Friend> friends, int mask) {
        int safe = clampPage(page, friends.size());
        var sorted = byDate ? friends : friends.stream()
                .sorted(Comparator.comparing(f -> Friend.normalizeName(f.getName()))).toList();
        var origin = new BirthdayView(BirthdayView.Screen.LIST, byDate ? "DATE" : "NAME", safe, mask);
        return FriendCards.overview(keyboard(lang, byDate, safe, friends.size(), mask), paginate(sorted, safe), origin.data(), lang);
    }

    public InlineKeyboardMarkup keyboard(Lang lang, boolean byDate, int page, int total) {
        return keyboard(lang, byDate, page, total, 0);
    }

    public InlineKeyboardMarkup keyboard(Lang lang, boolean byDate, int page, int total, int mask) {
        int safePage = clampPage(page, total);
        var view = new BirthdayView(BirthdayView.Screen.LIST, byDate ? "DATE" : "NAME", safePage, mask);
        List<InlineKeyboardRow> rows = new ArrayList<>();
        rows.add(new InlineKeyboardRow(
                InlineKeyboardButton.builder()
                        .text((byDate ? "✅ " : "") + Messages.get(lang, Messages.LIST_SORT_DATE))
                        .callbackData(mask == 0 ? "LIST_SORT_DATE_" + safePage : view.move("DATE", safePage).data()).build(),
                InlineKeyboardButton.builder()
                        .text((!byDate ? "✅ " : "") + Messages.get(lang, Messages.LIST_SORT_NAME))
                        .callbackData(mask == 0 ? "LIST_SORT_NAME_" + safePage : view.move("NAME", safePage).data()).build()
        ));
        int totalPages = totalPages(total);
        if (totalPages > 1) {
            InlineKeyboardRow nav = new InlineKeyboardRow();
            String mode = byDate ? "DATE" : "NAME";
            if (safePage > 0)
                nav.add(InlineKeyboardButton.builder().text("◀").callbackData(mask == 0 ? LIST_PAGE_PREFIX + mode + "_" + (safePage - 1) : view.move(mode, safePage - 1).data()).build());
            if (safePage < totalPages - 1)
                nav.add(InlineKeyboardButton.builder().text("▶").callbackData(mask == 0 ? LIST_PAGE_PREFIX + mode + "_" + (safePage + 1) : view.move(mode, safePage + 1).data()).build());
            rows.add(nav);
        }
        return view.controls(lang, InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    private List<Friend> paginate(List<Friend> all, int page) {
        int from = page * PAGE_SIZE;
        if (from >= all.size()) from = 0;
        int to = Math.min(from + PAGE_SIZE, all.size());
        return all.subList(from, to);
    }

    private int totalPages(int total) {
        return (int) Math.ceil((double) total / PAGE_SIZE);
    }

    private int clampPage(int page, int total) {
        int totalPages = Math.max(1, totalPages(total));
        return Math.max(0, Math.min(page, totalPages - 1));
    }

    private void appendFriend(StringBuilder sb, Friend f, LocalDate today, Lang lang) {
        long daysUntil = ChronoUnit.DAYS.between(today, f.nextBirthday(today));
        String relLabel = relationshipLabel(lang, f.getRelationship());
        String namePrefix = daysUntil == 0 ? "🎂 " : "";
        LocalDate next = f.nextBirthday(today);
        boolean alreadyHadBirthday = next.equals(today) || next.getYear() > today.getYear();

        sb.append(namePrefix).append("<b>").append(HtmlEscaper.escape(f.getName())).append("</b>")
                .append(relLabel).append("\n");

        List<String> firstLine = new ArrayList<>();
        firstLine.add(formatDateLabel(f, lang));
        firstLine.add(f.getZodiac());
        if (f.hasYear() && alreadyHadBirthday) {
            firstLine.add(Messages.yearsRu(lang, f.getAge(today)));
        }
        sb.append("↳ ").append(String.join(" ", firstLine)).append("\n");

        List<String> details = new ArrayList<>();
        if (!alreadyHadBirthday) {
            details.add(Messages.get(lang, Messages.LIST_DAYS_LEFT, daysUntil));
        } else if (daysUntil == 0) {
            details.add(Messages.get(lang, Messages.LIST_DAYS_TODAY));
        }
        if (f.hasYear()) {
            if (!alreadyHadBirthday) {
                details.add(Messages.get(lang, Messages.LIST_WILL_TURN, Messages.yearsRu(lang, f.getNextAge(today))));
            }
        }
        if (!details.isEmpty()) {
            sb.append("  ").append(String.join(" ", details)).append("\n");
        }
        sb.append("\n");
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
}
