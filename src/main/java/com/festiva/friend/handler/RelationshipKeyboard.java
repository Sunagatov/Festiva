package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.entity.Relationship;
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

    private RelationshipKeyboard() {}

    private enum Group {
        COUPLE(Messages.REL_COUPLE, PARTNER, WIFE, HUSBAND, FIANCE, FIANCEE),
        FAMILY(Messages.REL_FAMILY, MUM, DAD, SISTER, BROTHER, DAUGHTER, SON),
        RELATIVES(Messages.REL_RELATIVES,
                GRANDMOTHER, GRANDFATHER, AUNT, UNCLE, NEPHEW, NIECE, GRANDSON, GRANDDAUGHTER,
                GREAT_GRANDMOTHER, GREAT_GRANDFATHER, GREAT_GRANDCHILD, COUSIN, GODMOTHER, GODFATHER, GODSON, GODDAUGHTER,
                MOTHER_IN_LAW, FATHER_IN_LAW, DAUGHTER_IN_LAW, SON_IN_LAW, STEPMUM, STEPDAD, STEPDAUGHTER, STEPSON),
        FRIENDS(Messages.REL_FRIENDS, FRIEND, BEST_FRIEND, CHILDHOOD_FRIEND, ONLINE_FRIEND, FAMILY_FRIEND,
                ACQUAINTANCE, NEIGHBOUR, ROOMMATE),
        WORK(Messages.REL_WORK, COLLEAGUE, MANAGER, EMPLOYEE, CLIENT, BUSINESS_PARTNER),
        STUDY(Messages.REL_STUDY, CLASSMATE, UNIVERSITY_FRIEND, TEACHER, STUDENT, MENTOR, COACH, TEAMMATE);

        final String key;
        final List<Relationship> choices;

        Group(String key, Relationship... choices) {
            this.key = key;
            this.choices = List.of(choices);
        }

        int pages() {
            return Math.ceilDiv(choices.size(), PAGE_SIZE);
        }

        String route(int page) {
            return NAV + name() + ":" + page;
        }

        InlineKeyboardButton open(Lang lang, String prefix) {
            return button(Messages.get(lang, key), prefix + route(1));
        }
    }

    static CallbackResult home(Lang lang, String name, String prefix) {
        return new CallbackResult(prompt(lang, name), InlineKeyboardMarkup.builder().keyboard(List.of(
                new InlineKeyboardRow(Group.COUPLE.open(lang, prefix), Group.FAMILY.open(lang, prefix)),
                new InlineKeyboardRow(Group.RELATIVES.open(lang, prefix), Group.FRIENDS.open(lang, prefix)),
                new InlineKeyboardRow(Group.WORK.open(lang, prefix), Group.STUDY.open(lang, prefix)),
                new InlineKeyboardRow(choice(lang, prefix, PET), choice(lang, prefix, OTHER)),
                new InlineKeyboardRow(button(Messages.get(lang, Messages.RELATIONSHIP_SKIP), prefix + "SKIP"))
        )).build());
    }

    static CallbackResult navigate(Lang lang, String name, String prefix, String route) {
        if (HOME.equals(route)) return home(lang, name, prefix);
        for (Group group : Group.values()) {
            for (int page = 1; page <= group.pages(); page++) {
                if (group.route(page).equals(route)) return show(lang, name, prefix, group, page);
            }
        }
        return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
    }

    private static CallbackResult show(Lang lang, String name, String prefix, Group group, int page) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        int end = Math.min(page * PAGE_SIZE, group.choices.size());
        for (int i = (page - 1) * PAGE_SIZE; i < end; i++) {
            InlineKeyboardRow row = new InlineKeyboardRow(choice(lang, prefix, group.choices.get(i)));
            // Keep related pairs together only when both labels are short.
            if ((group == Group.FAMILY || group == Group.RELATIVES) && i % 2 == 0 && i + 1 < end
                    && compact(group.choices.get(i), lang) && compact(group.choices.get(i + 1), lang)) {
                row.add(choice(lang, prefix, group.choices.get(++i)));
            }
            rows.add(row);
        }
        String heading = Messages.get(lang, group.key);
        if (group.pages() > 1) {
            heading += " · " + page + " / " + group.pages();
            InlineKeyboardRow arrows = new InlineKeyboardRow();
            if (page > 1) arrows.add(button("◀️", prefix + group.route(page - 1)));
            if (page < group.pages()) arrows.add(button("▶️", prefix + group.route(page + 1)));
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
