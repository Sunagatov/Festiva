package com.festiva.command;

import com.festiva.friend.api.FriendAction;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.command.handler.BirthdayView;
import com.festiva.command.handler.StatsCommandHandler;
import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.command.handler.UpcomingBirthdaysCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;

import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MessageBuilder {

    public static final String COFFEE_URL = "https://buymeacoffee.com/lucky_1uck";

    public static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT);

    private MessageBuilder() {}

    public static String birthdayLabel(Friend friend, Lang lang) {
        var birthday = friend.getBirthMonthDay();
        String month = birthday.getMonth().getDisplayName(TextStyle.SHORT, lang.locale()).replace(".", "");
        String abbreviation = Character.toUpperCase(month.charAt(0)) + month.substring(1, Math.min(3, month.length()));
        String date = birthday.getDayOfMonth() + " " + abbreviation;
        return friend.hasYear() ? date + " " + friend.getBirthYear() : date;
    }

    public static String relationshipSuffix(Lang lang, Relationship relationship) {
        return relationship == null ? "" : " " + relationship.label(lang);
    }

    public static InlineKeyboardButton coffeeButton(Lang lang) {
        return InlineKeyboardButton.builder()
                .text(Messages.get(lang, Messages.SUPPORT_COFFEE_BTN))
                .url(COFFEE_URL)
                .build();
    }

    public static String help(Lang lang) {
        return Messages.get(lang, "help_title") + "\n\n" + Messages.get(lang, Messages.MENU);
    }

    public static InlineKeyboardMarkup coffeeMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(coffeeButton(lang))))
                .build();
    }

    public static String coffeeLink(Lang lang) {
        return "<a href=\"" + COFFEE_URL + "\">"
                + Messages.get(lang, Messages.SUPPORT_COFFEE_BTN) + "</a>";
    }

    public static SendMessage html(long chatId, String text) {
        return SendMessage.builder().chatId(chatId).parseMode("HTML").text(text).build();
    }

    public static SendMessage html(long chatId, String text, InlineKeyboardMarkup markup) {
        return SendMessage.builder().chatId(chatId).parseMode("HTML").text(text).replyMarkup(markup).build();
    }

    public static SendMessage html(long chatId, String text, ReplyKeyboardMarkup markup) {
        return SendMessage.builder().chatId(chatId).parseMode("HTML").text(text).replyMarkup(markup).build();
    }

    public static InlineKeyboardMarkup emptyStateAddMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.REMOVE_EMPTY_ADD))
                                .callbackData(FriendAction.ACTION_ADD)
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup listButtonMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_LIST))
                                .callbackData("LIST_SORT_DATE_0")
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup addAndListMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_LIST))
                                .callbackData("LIST_SORT_DATE_0")
                                .build(),
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_ADD_ANOTHER))
                                .callbackData(FriendAction.ACTION_ADD)
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup editAndListMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_EDIT))
                                .callbackData(MoreCommandHandler.CALLBACK_EDIT)
                                .build(),
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_LIST))
                                .callbackData("LIST_SORT_DATE_0")
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup searchResultsMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(
                        new InlineKeyboardRow(
                                InlineKeyboardButton.builder()
                                        .text(Messages.get(lang, Messages.QUICK_EDIT))
                                        .callbackData(MoreCommandHandler.CALLBACK_EDIT)
                                        .build(),
                                InlineKeyboardButton.builder()
                                        .text(Messages.get(lang, Messages.QUICK_LIST))
                                        .callbackData("LIST_SORT_DATE_0")
                                        .build()
                        ),
                        backToMoreRow(lang)
                ))
                .build();
    }

    public static InlineKeyboardMarkup exportEmptyMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(
                        new InlineKeyboardRow(
                                InlineKeyboardButton.builder()
                                        .text(Messages.get(lang, Messages.QUICK_ADD_ANOTHER))
                                        .callbackData(FriendAction.ACTION_ADD)
                                        .build()
                        ),
                        backToMoreRow(lang)
                ))
                .build();
    }

    public static InlineKeyboardMarkup todayEmptyMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.TODAY_BTN_UPCOMING))
                                .callbackData(UpcomingBirthdaysCommandHandler.UPCOMING_DAYS_PREFIX + "30")
                                .build(),
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_ADD_ANOTHER))
                                .callbackData(FriendAction.ACTION_ADD)
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup todayCelebrationMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.QUICK_LIST))
                                .callbackData("LIST_SORT_DATE_0")
                                .build(),
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.TODAY_BTN_UPCOMING))
                                .callbackData(UpcomingBirthdaysCommandHandler.UPCOMING_DAYS_PREFIX + "30")
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup statsMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder().keyboard(List.of(
                new InlineKeyboardRow(
                        BirthdayView.button(Messages.get(lang, Messages.STATS_MONTHS), StatsCommandHandler.PREFIX + "MONTHS"),
                        BirthdayView.button(Messages.get(lang, Messages.STATS_AGES), StatsCommandHandler.PREFIX + "AGES")),
                new InlineKeyboardRow(
                        BirthdayView.button(Messages.get(lang, Messages.STATS_ZODIAC), StatsCommandHandler.PREFIX + "ZODIAC"),
                        BirthdayView.button(Messages.get(lang, Messages.MORE_JUBILEE_BTN), MoreCommandHandler.CALLBACK_JUBILEE)),
                new InlineKeyboardRow(
                        BirthdayView.button(Messages.get(lang, Messages.QUICK_LIST), "LIST_SORT_DATE_0"),
                        BirthdayView.button(Messages.get(lang, Messages.STATS_REL), StatsCommandHandler.PREFIX + "REL")),
                backToMoreRow(lang))).build();
    }

    public static InlineKeyboardMarkup backToStatsMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder().keyboard(List.of(new InlineKeyboardRow(
                BirthdayView.button(Messages.get(lang, Messages.MORE_BACK_BTN), MoreCommandHandler.CALLBACK_STATS)))).build();
    }

    public static InlineKeyboardMarkup upcomingMarkup(Lang lang, int activeDays, BirthdayView view) {
        InlineKeyboardRow filter = new InlineKeyboardRow();
        for (int d : new int[]{7, 14, 30}) {
            String label = (d == activeDays ? "✅ " : "") + d + Messages.get(lang, Messages.UPCOMING_DAYS_SUFFIX);
            String target = view.mask() == 0 ? UpcomingBirthdaysCommandHandler.UPCOMING_DAYS_PREFIX + d
                    : view.move(String.valueOf(d), 0).data();
            filter.add(BirthdayView.button(label, target));
        }
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(
                        filter,
                        new InlineKeyboardRow(
                                InlineKeyboardButton.builder()
                                        .text(Messages.get(lang, Messages.QUICK_LIST))
                                        .callbackData("LIST_SORT_DATE_0")
                                        .build(),
                                InlineKeyboardButton.builder()
                                        .text(Messages.get(lang, Messages.MORE_JUBILEE_BTN))
                                        .callbackData(MoreCommandHandler.CALLBACK_JUBILEE)
                                        .build()
                        ),
                        backToMoreRow(lang)
                ))
                .build();
    }

    public static InlineKeyboardMarkup browseMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(
                        new InlineKeyboardRow(
                                InlineKeyboardButton.builder()
                                        .text(Messages.get(lang, Messages.MORE_BROWSE_BTN))
                                        .callbackData(MoreCommandHandler.CALLBACK_BROWSE)
                                        .build()
                        ),
                        Navigation.back(lang, "NAV:events")
                ))
                .build();
    }

    public static InlineKeyboardMarkup settingsButtonMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.MORE_SETTINGS_BTN))
                                .callbackData(MoreCommandHandler.CALLBACK_SETTINGS)
                                .build())))
                .build();
    }

    public static InlineKeyboardMarkup backToMoreMarkup(Lang lang) {
        return InlineKeyboardMarkup.builder()
                .keyboard(List.of(backToMoreRow(lang)))
                .build();
    }

    public static InlineKeyboardRow backToMoreRow(Lang lang) {
        return new InlineKeyboardRow(
                InlineKeyboardButton.builder()
                        .text(Messages.get(lang, Messages.MORE_BACK_BTN))
                        .callbackData(MoreCommandHandler.CALLBACK_BACK)
                        .build());
    }

    public static InlineKeyboardMarkup withBackToMore(Lang lang, InlineKeyboardMarkup markup) {
        return withBack(lang, markup, MoreCommandHandler.CALLBACK_BACK);
    }

    public static InlineKeyboardMarkup withBack(Lang lang, InlineKeyboardMarkup markup, String target) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        if (markup != null) rows.addAll(markup.getKeyboard());
        rows.add(Navigation.back(lang, target));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public static InlineKeyboardMarkup withPagination(InlineKeyboardMarkup markup,
                                                       String callbackPrefix,
                                                       int page,
                                                       int totalPages) {
        if (totalPages <= 1) {
            return markup;
        }
        List<InlineKeyboardRow> rows = new ArrayList<>();
        InlineKeyboardRow navigation = new InlineKeyboardRow();
        if (page > 0) {
            navigation.add(InlineKeyboardButton.builder()
                    .text("◀")
                    .callbackData(callbackPrefix + (page - 1))
                    .build());
        }
        if (page < totalPages - 1) {
            navigation.add(InlineKeyboardButton.builder()
                    .text("▶")
                    .callbackData(callbackPrefix + (page + 1))
                    .build());
        }
        rows.add(navigation);
        if (markup != null) {
            rows.addAll(markup.getKeyboard());
        }
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    // EN labels → command
    private static final Map<String, String> LABEL_TO_COMMAND_EN = Map.ofEntries(
            Map.entry("➕ Add", "NAV:add"),
            Map.entry("🎉 Events", "NAV:events"),
            Map.entry("⚙️ Settings", "/settings"),
            Map.entry("☰ More", "/more"),
            Map.entry("🎂 Today", "/today"),
            Map.entry("📅 This month", "/thismonth"),
            Map.entry("👥 Friends", "/list"),
            Map.entry("⚙️ More", "/more"),
            Map.entry("\uD83D\uDDD1 Remove", "/remove"),
            Map.entry("\uD83D\uDCCB List", "/list"),
            Map.entry("\uD83C\uDF82 Birthdays", "/birthdays"),
            Map.entry("\uD83D\uDD14 Upcoming", "/upcoming"),
            Map.entry("\uD83C\uDF89 Today", "/today"),
            Map.entry("\uD83C\uDFC6 Jubilee", "/jubilee"),
            Map.entry("\uD83D\uDCDD Edit", "/edit"),
            Map.entry("\uD83C\uDF10 Language", "/language"),
            Map.entry("\uD83D\uDCD6 Menu", "/menu"),
            Map.entry("ℹ️ About", "/about"),
            Map.entry("\uD83D\uDD0D Search", "/search"),
            Map.entry("\uD83D\uDCCA Stats", "/stats"),
            Map.entry("\uD83D\uDD27 Settings", "/settings")
    );

    // RU labels → command
    private static final Map<String, String> LABEL_TO_COMMAND_RU = Map.ofEntries(
            Map.entry("➕ Добавить", "NAV:add"),
            Map.entry("🎉 Праздники", "NAV:events"),
            Map.entry("⚙️ Настройки", "/settings"),
            Map.entry("☰ Ещё", "/more"),
            Map.entry("🎂 Сегодня", "/today"),
            Map.entry("📅 Этот месяц", "/thismonth"),
            Map.entry("👥 Друзья", "/list"),
            Map.entry("⚙️ Ещё", "/more"),
            Map.entry("\uD83D\uDDD1 Удалить", "/remove"),
            Map.entry("\uD83D\uDCCB Список", "/list"),
            Map.entry("\uD83C\uDF82 Дни рождения", "/birthdays"),
            Map.entry("\uD83D\uDD14 Ближайшие", "/upcoming"),
            Map.entry("\uD83C\uDF89 Сегодня", "/today"),
            Map.entry("\uD83C\uDFC6 Юбилеи", "/jubilee"),
            Map.entry("\uD83D\uDCDD Изменить", "/edit"),
            Map.entry("\uD83C\uDF10 Язык", "/language"),
            Map.entry("\uD83D\uDCD6 Меню", "/menu"),
            Map.entry("ℹ️ О боте", "/about"),
            Map.entry("\uD83D\uDD0D Поиск", "/search"),
            Map.entry("\uD83D\uDCCA Статистика", "/stats"),
            Map.entry("\uD83D\uDD27 Настройки", "/settings")
    );

    public static final Map<String, String> LABEL_TO_COMMAND;
    static {
        var combined = new java.util.HashMap<String, String>();
        combined.putAll(LABEL_TO_COMMAND_EN);
        combined.putAll(LABEL_TO_COMMAND_RU);
        LABEL_TO_COMMAND = java.util.Collections.unmodifiableMap(combined);
    }

    public static ReplyKeyboardMarkup mainMenu(com.festiva.i18n.Lang lang) {
        boolean ru = lang == com.festiva.i18n.Lang.RU;
        return ReplyKeyboardMarkup.builder()
                .keyboard(List.of(
                        new KeyboardRow(List.of(
                                new KeyboardButton(ru ? "➕ Добавить" : "➕ Add"),
                                new KeyboardButton(ru ? "🎉 Праздники" : "🎉 Events"))),
                        new KeyboardRow(List.of(
                                new KeyboardButton(ru ? "👥 Друзья" : "👥 Friends"),
                                new KeyboardButton(ru ? "🔔 Ближайшие" : "🔔 Upcoming"))),
                        new KeyboardRow(List.of(
                                new KeyboardButton(ru ? "⚙️ Настройки" : "⚙️ Settings"),
                                new KeyboardButton(ru ? "☰ Ещё" : "☰ More")))
                ))
                .resizeKeyboard(true)
                .isPersistent(true)
                .build();
    }
}
