package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.entity.RelationshipGroup;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.util.HtmlEscaper;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.ArrayList;
import java.util.List;

import static com.festiva.friend.entity.Relationship.*;

final class RelationshipKeyboard {
    static final String NAV = "NAV:";
    private static final String HOME = NAV + "HOME";
    private static final int PAGE_SIZE = 8;

    private static final List<String> FRIEND_SECTIONS = List.of(
            "rel_via_family", "rel_acquaintances", "rel_daily", "rel_more_friends");

    private RelationshipKeyboard() {}

    private static int pages(RelationshipGroup group) {
        return Math.ceilDiv(group.choices.size(), PAGE_SIZE);
    }

    private static String route(RelationshipGroup group, int page) {
        return NAV + group.name() + ":" + page;
    }

    private static InlineKeyboardButton open(RelationshipGroup group, Lang lang, String prefix) {
        return button(group.label(lang), prefix + route(group, 1));
    }

    private static InlineKeyboardRow relativesShortcut(Lang lang, String prefix, String key, Relationship target) {
        var group = RelationshipGroup.RELATIVES;
        int page = group.choices.indexOf(target) / PAGE_SIZE + 1;
        return new InlineKeyboardRow(button(Messages.get(lang, key), prefix + route(group, page)));
    }

    static CallbackResult home(Lang lang, String name, String prefix, String back) {
        return new CallbackResult(prompt(lang, name), InlineKeyboardMarkup.builder().keyboard(List.of(
                new InlineKeyboardRow(open(RelationshipGroup.COUPLE, lang, prefix), open(RelationshipGroup.FAMILY, lang, prefix)),
                new InlineKeyboardRow(open(RelationshipGroup.RELATIVES, lang, prefix), open(RelationshipGroup.FRIENDS, lang, prefix)),
                new InlineKeyboardRow(open(RelationshipGroup.WORK, lang, prefix), open(RelationshipGroup.STUDY, lang, prefix)),
                new InlineKeyboardRow(choice(lang, prefix, PET), choice(lang, prefix, OTHER)),
                new InlineKeyboardRow(button(Messages.get(lang, "rel_custom"), prefix + "CUSTOM"),
                        button(Messages.get(lang, Messages.RELATIONSHIP_SKIP), prefix + "SKIP")),
                new InlineKeyboardRow(button(Messages.get(lang, Messages.MORE_BACK_BTN), back))
        )).build());
    }

    static CallbackResult navigate(Lang lang, String name, String prefix, String route) {
        for (RelationshipGroup group : RelationshipGroup.values()) {
            if (group.choices.size() < 2) continue;
            for (int page = 1; page <= pages(group); page++) {
                if (route(group, page).equals(route)) return show(lang, name, prefix, group, page);
            }
        }
        return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
    }

    private static CallbackResult show(Lang lang, String name, String prefix, RelationshipGroup group, int page) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        int end = Math.min(page * PAGE_SIZE, group.choices.size());
        boolean pairShortLabels = group == RelationshipGroup.FAMILY || group == RelationshipGroup.RELATIVES
                || group == RelationshipGroup.FRIENDS;
        for (int i = (page - 1) * PAGE_SIZE; i < end; i++) {
            InlineKeyboardRow row = new InlineKeyboardRow(choice(lang, prefix, group.choices.get(i)));
            // Keep related pairs together only when both labels are short.
            if (pairShortLabels && i % 2 == 0 && i + 1 < end
                    && compact(group.choices.get(i), lang) && compact(group.choices.get(i + 1), lang)) {
                row.add(choice(lang, prefix, group.choices.get(++i)));
            }
            rows.add(row);
        }
        if (group == RelationshipGroup.RELATIVES && page == 1) {
            rows.add(relativesShortcut(lang, prefix, Messages.REL_MORE_IN_LAWS, HUSBANDS_MOTHER));
            rows.add(relativesShortcut(lang, prefix, Messages.REL_COUSINS_SIBLINGS, FEMALE_COUSIN));
            rows.add(relativesShortcut(lang, prefix, Messages.REL_EXTENDED_FAMILY, GREAT_NIECE));
        }
        String heading = group.label(lang);
        if (group == RelationshipGroup.FRIENDS) {
            if (page == 1) {
                for (int i = 0; i < FRIEND_SECTIONS.size(); i += 2) {
                    rows.add(new InlineKeyboardRow(
                            button(Messages.get(lang, FRIEND_SECTIONS.get(i)), prefix + route(group, i + 2)),
                            button(Messages.get(lang, FRIEND_SECTIONS.get(i + 1)), prefix + route(group, i + 3))));
                }
            } else {
                heading = Messages.get(lang, FRIEND_SECTIONS.get(page - 2));
                rows.add(new InlineKeyboardRow(button("← " + group.label(lang), prefix + route(group, 1))));
            }
        } else if (pages(group) > 1) {
            heading += " · " + page + " / " + pages(group);
            InlineKeyboardRow arrows = new InlineKeyboardRow();
            if (page > 1) arrows.add(button("◀️", prefix + route(group, page - 1)));
            if (page < pages(group)) arrows.add(button("▶️", prefix + route(group, page + 1)));
            rows.add(arrows);
        }
        rows.add(new InlineKeyboardRow(button(Messages.get(lang, Messages.REL_BACK), prefix + HOME)));
        return new CallbackResult(heading + "\n" + prompt(lang, name), InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    private static boolean compact(Relationship relationship, Lang lang) {
        String label = relationship.label(lang);
        return label.codePointCount(0, label.length()) <= 12;
    }

    private static String prompt(Lang lang, String name) {
        return Messages.get(lang, Messages.RELATIONSHIP_PICK, HtmlEscaper.escape(name));
    }

    private static InlineKeyboardButton choice(Lang lang, String prefix, Relationship relationship) {
        return button(relationship.label(lang), prefix + relationship.name());
    }

    private static InlineKeyboardButton button(String text, String data) {
        return InlineKeyboardButton.builder().text(text).callbackData(data).build();
    }
}
