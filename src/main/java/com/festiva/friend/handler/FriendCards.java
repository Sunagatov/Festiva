package com.festiva.friend.handler;

import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.util.HtmlEscaper;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static com.festiva.command.handler.BirthdayView.button;

public final class FriendCards {
    public static final String LIST = "BV:LIST:DATE:0:0";

    private FriendCards() {}

    public static String summary(Friend friend, Lang lang) {
        var date = friend.getBirthMonthDay();
        return "👤 <b>" + HtmlEscaper.escape(friend.getName()) + "</b>"
                + (friend.getRelationship() == null ? "" : "\n" + HtmlEscaper.escape(friend.relationshipLabel(lang)))
                + "\n🎂 " + date.getDayOfMonth() + " " + date.getMonth().getDisplayName(TextStyle.FULL, lang.locale())
                + (friend.hasYear() ? " " + friend.getBirthYear() : "") + " · " + friend.getZodiac();
    }

    public static String shortDate(LocalDate date, Lang lang) {
        return date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", lang.locale())).replace(".", "");
    }

    static String listLabel(Friend friend, Lang lang, LocalDate today, boolean showYear) {
        String name = shortName(friend);
        String date = shortDate(friend.getBirthMonthDay().atYear(2000), lang);
        if (showYear && friend.hasYear()) date += " " + friend.getBirthYear();
        String icon = friend.getRelationship() == null ? "👤" : friend.relationshipLabel(lang).split(" ", 2)[0];
        if (friend.nextBirthday(today).equals(today)) icon = "🎂";
        return date + " · " + name + " " + icon;
    }

    public static String label(Friend friend) {
        return label(friend, true);
    }

    private static String shortName(Friend friend) {
        String name = friend.getName().replaceAll("\\s+", " ");
        if (name.codePointCount(0, name.length()) > 22)
            name = name.substring(0, name.offsetByCodePoints(0, 21)) + "…";
        return name;
    }

    private static String label(Friend friend, boolean showYear) {
        return "👤 " + shortName(friend) + "  %02d.%02d".formatted(friend.getBirthDay(), friend.getBirthMonth())
                + (showYear && friend.hasYear() ? "." + friend.getBirthYear() : "");
    }

    public static boolean selectable(Friend friend) {
        return friend.getId() != null && friend.getId().matches("[a-zA-Z0-9_-]{1,24}");
    }

    public static boolean interactive(List<Friend> page) {
        return !page.isEmpty() && page.stream().allMatch(FriendCards::selectable);
    }

    public static String headline(String header, Lang lang, int index, int pages) {
        return header + (pages > 1 ? "\n" + Messages.get(lang, Messages.LIST_PAGE, index + 1, pages) : "");
    }

    /** Shared by list, search and month browsing. Past birthdays show the current age. */
    public static void appendDetails(StringBuilder text, Friend friend, LocalDate today, Lang lang) {
        LocalDate birthday = friend.birthdayInYear(today.getYear());
        if (birthday.equals(today)) text.append("🎂 ");
        text.append("<b>").append(HtmlEscaper.escape(friend.getName())).append("</b>")
                .append(MessageBuilder.relationshipSuffix(lang, friend))
                .append("\n↳ ").append(MessageBuilder.birthdayLabel(friend, lang)).append(" ").append(friend.getZodiac());
        if (birthday.isAfter(today)) {
            text.append("\n  ").append(Messages.daysLeft(lang, ChronoUnit.DAYS.between(today, birthday)));
            if (friend.hasYear()) {
                text.append(" ").append(Messages.get(lang, Messages.LIST_WILL_TURN, Messages.yearsRu(lang, friend.getNextAge(today))));
            }
        } else {
            if (friend.hasYear()) text.append(" ").append(Messages.yearsRu(lang, friend.getAge(today)));
            if (birthday.equals(today)) text.append("\n  ").append(Messages.get(lang, Messages.LIST_DAYS_TODAY));
        }
        text.append("\n\n");
    }

    public static InlineKeyboardMarkup overview(InlineKeyboardMarkup controls, List<Friend> page, String origin, Lang lang) {
        if (!interactive(page)) return controls;
        var rows = new ArrayList<>(buttons(controls, page, origin).getKeyboard());
        var details = button(Messages.get(lang, "card_details"), "FD:" + origin);
        var last = rows.getLast();
        if (last.size() == 1 && last.getFirst().getCallbackData() != null && last.getFirst().getCallbackData().startsWith("BV:"))
            rows.set(rows.size() - 1, new InlineKeyboardRow(last.getFirst(), details));
        else rows.add(new InlineKeyboardRow(details));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static InlineKeyboardMarkup back(String origin, Lang lang) {
        var row = new InlineKeyboardRow(button(Messages.get(lang, Messages.MORE_BACK_BTN), origin));
        return InlineKeyboardMarkup.builder().keyboard(List.of(row)).build();
    }

    public static InlineKeyboardMarkup buttons(InlineKeyboardMarkup controls, List<Friend> page, String origin) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (Friend friend : page) {
            if (!selectable(friend)) continue;
            boolean showYear = !origin.startsWith("BV:LIST:") || page.stream().anyMatch(other ->
                    other != friend && other.getBirthMonthDay().equals(friend.getBirthMonthDay())
                            && other.getName().equalsIgnoreCase(friend.getName()));
            rows.add(new InlineKeyboardRow(button(label(friend, showYear), open(friend, origin))));
        }
        rows.addAll(controls.getKeyboard());
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static String open(Friend friend, String origin) {
        return "FC:open:" + friend.getId() + ":" + origin;
    }

    public static void addChat(InlineKeyboardRow row, Friend friend, Lang lang) {
        if (FriendService.validUsername(friend.getTelegramUsername()))
            row.add(InlineKeyboardButton.builder().text(Messages.get(lang, "write"))
                    .url("https://t.me/" + friend.getTelegramUsername()).build());
    }
}
