package com.festiva.command.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.RelationshipGroup;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// Message-local navigation. Callback data contains only screen, date/sort, page and group bits.
public record BirthdayView(Screen screen, String value, int page, int mask) {
    public enum Screen { GRID, MONTH, DAY, LIST, UPCOMING, THIS_MONTH, MISSED, JUBILEE }
    public static final String PREFIX = "BV:";
    public static final String IGNORE = "BV:IGNORE";
    public static final String TODAY = "BV:TODAY";
    private static final int ALL = java.util.Arrays.stream(RelationshipGroup.values())
            .mapToInt(group -> group.bit).reduce(0, (a, b) -> a | b);

    public BirthdayView {
        checkMask(mask);
        if (page < 0 || page > 99) throw new IllegalArgumentException();
        boolean valid = switch (screen) {
            case GRID, MONTH -> YearMonth.parse(value).getYear() >= 1 && value.length() == 7;
            case DAY -> LocalDate.parse(value).getYear() >= 1 && value.length() == 10;
            case UPCOMING -> Set.of("7", "14", "30").contains(value);
            case JUBILEE -> value.equals("-");
            case LIST, THIS_MONTH, MISSED -> value.equals("DATE") || value.equals("NAME");
        };
        if (!valid) throw new IllegalArgumentException();
    }

    static void checkMask(int mask) {
        if ((mask & ~ALL) != 0) throw new IllegalArgumentException();
    }

    public static BirthdayView grid(YearMonth month, int mask) {
        return new BirthdayView(Screen.GRID, month.toString(), 0, mask);
    }

    public String data() {
        return PREFIX + screen + ":" + value + ":" + page + ":" + mask;
    }

    static BirthdayView parse(String[] parts) {
        if (parts.length != 5 && parts.length != 6) throw new IllegalArgumentException();
        return new BirthdayView(Screen.valueOf(parts[1]), parts[2], Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
    }

    public BirthdayView move(String newValue, int newPage) {
        return new BirthdayView(screen, newValue, newPage, mask);
    }

    boolean includes(Friend friend) {
        return mask == 0 || (mask & RelationshipGroup.of(friend.getRelationship()).bit) != 0;
    }

    public static InlineKeyboardButton button(String label, String data) {
        return InlineKeyboardButton.builder().text(label).callbackData(data).build();
    }

    public static InlineKeyboardButton calendar(Lang lang) {
        return button(Messages.get(lang, Messages.CALENDAR_BTN), TODAY);
    }

    public InlineKeyboardButton filters(Lang lang) {
        String count = mask == 0 ? "" : " (" + Integer.bitCount(mask) + ")";
        return button(Messages.get(lang, Messages.FILTER_BUTTON) + count, data() + ":" + mask);
    }

    InlineKeyboardMarkup paginate(InlineKeyboardMarkup base, String legacyPrefix, int totalPages) {
        var rows = new ArrayList<>(base.getKeyboard());
        var nav = new InlineKeyboardRow();
        if (page > 0) nav.add(button("◀", pageData(legacyPrefix, page - 1)));
        if (page + 1 < totalPages) nav.add(button("▶", pageData(legacyPrefix, page + 1)));
        if (!nav.isEmpty()) rows.addFirst(nav);
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private String pageData(String legacyPrefix, int target) {
        return mask == 0 ? legacyPrefix + target : move(value, target).data();
    }

    public InlineKeyboardMarkup controls(Lang lang, InlineKeyboardMarkup markup) {
        List<InlineKeyboardRow> rows = new ArrayList<>(markup.getKeyboard());
        var actions = new InlineKeyboardRow(filters(lang));
        if (screen == Screen.THIS_MONTH || screen == Screen.LIST) {
            actions.add(button(Messages.get(lang, Messages.CALENDAR_BTN), TODAY + ":" + mask));
        }
        rows.add(actions);
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    CallbackResult menu(Lang lang, int draft, List<Friend> candidates) {
        checkMask(draft);
        var applied = new BirthdayView(screen, value, 0, draft);
        long count = candidates.stream().filter(applied::includes).count();
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (var group : RelationshipGroup.values()) {
            if (rows.isEmpty() || rows.getLast().size() == 2) rows.add(new InlineKeyboardRow());
            String label = group.shortLabel(lang);
            rows.getLast().add(button(((draft & group.bit) != 0 ? "✅ " : "⬜ ") + label,
                    data() + ":" + (draft ^ group.bit)));
        }
        rows.add(new InlineKeyboardRow(button(Messages.get(lang, Messages.FILTER_APPLY, count), applied.data())));
        rows.add(new InlineKeyboardRow(button(Messages.get(lang, Messages.MORE_BACK_BTN), data()),
                button(Messages.get(lang, Messages.FILTER_RESET), new BirthdayView(screen, value, 0, 0).data())));
        return new CallbackResult(Messages.get(lang, Messages.FILTER_HEADER),
                InlineKeyboardMarkup.builder().keyboard(rows).build());
    }
}
