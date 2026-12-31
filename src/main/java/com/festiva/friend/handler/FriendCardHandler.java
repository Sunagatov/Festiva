package com.festiva.friend.handler;

import com.festiva.holiday.UpcomingEventsHandler;
import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.command.handler.BirthdayView;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.notification.ReminderInterval;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.DateTimeException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.i18n.Messages.get;

@Component
@RequiredArgsConstructor
public class FriendCardHandler {
    private final com.festiva.notification.ReminderJournal journal;
    private final FriendService friends;
    private final EditCallbackHandler edit;
    private final UserDateService dates;
    private final UserPreferenceService prefs;
    private final FriendWorkflowSessionService workflow;
    private final UserStateService states;

    // Only allow navigation as a return address, never an arbitrary callback or a write.
    private boolean validOrigin(String origin) {
        if (UpcomingEventsHandler.isPage(origin)) return true;
        if (origin.matches("(SEARCH|TODAY)_PAGE_[0-9]{1,2}|BD_[0-9]{1,7}")) return true;
        return origin.startsWith("BV:") && origin.length() <= 25
                && BirthdayView.parse(origin.split(":", -1)).data().equals(origin);
    }

    public CallbackResult handle(String data, long user, Lang lang) {
        try {
            String[] p = data.split(":", 4);
            if (p.length != 4) return expired(lang);
            String action = p[1], id = p[2], origin = p[3];
            Friend f = null;
            if (id.equals("-") && origin.equals("MORE_SETTINGS")) {
                if (!action.matches("times|[ds][0-9]{1,2}")) return expired(lang);
            } else {
                if (!id.matches("[a-zA-Z0-9_-]{1,24}") || !validOrigin(origin)) return expired(lang);
                f = friends.findOwnedFriend(id, user).orElse(null);
                if (f == null) return expired(lang);
            }
            String suffix = ":" + id + ":" + origin;
            if (action.matches("times|reset|[ds][0-9]{1,2}"))
                return intervals(user, f, lang, action, suffix);
            if ("open".equals(action)) {
                if (states.getState(user) != BotState.IDLE) states.clearState(user);
                return card(user, f, lang, origin);
            }
            String back = FriendCards.open(f, origin);
            if ("edit".equals(action)) {
                if (states.getState(user) != BotState.IDLE) states.clearState(user);
                return edit.menu(f, lang, origin);
            }
            if ("note".equals(action) && f.getNote() != null) {
                if (states.getState(user) != BotState.IDLE) states.clearState(user);
                return result(get(lang, "note") + " · <b>" + HtmlEscaper.escape(f.getName()) + "</b>\n\n"
                        + HtmlEscaper.escape(f.getNote()),
                        new InlineKeyboardRow(button(get(lang, "change"), "FC:input" + suffix),
                                button(get(lang, "erase"), "FC:erase" + suffix)), back(lang, back));
            }
            if ("input".equals(action) || "note".equals(action) || "user".equals(action)) {
                boolean note = !"user".equals(action);
                states.clearState(user);
                workflow.startCardInput(user, id, origin);
                states.setState(user, note ? BotState.WAITING_FOR_NOTE : BotState.WAITING_FOR_USERNAME);
                var controls = back(lang, "input".equals(action) ? "FC:note" + suffix : "FC:edit" + suffix);
                if (!note && f.getTelegramUsername() != null)
                    controls.add(button(get(lang, "erase"), "FC:unlink" + suffix));
                return result(get(lang, note ? "note_prompt" : "username_prompt", HtmlEscaper.escape(f.getName())), controls);
            }
            if ("erase".equals(action) || "unlink".equals(action)) {
                var saved = "erase".equals(action) ? friends.updateNote(user, id, null)
                        : friends.updateUsername(user, id, null);
                states.clearState(user);
                return saved.map(updated -> card(user, updated, lang, origin)).orElseGet(() -> expired(lang));
            }
            return expired(lang);
        } catch (DateTimeException | IllegalArgumentException invalid) {
            return expired(lang);
        }
    }

    public SendMessage input(long user, Lang lang, String text, BotState state) {
        String id = workflow.getPendingId(user);
        String origin = workflow.origin(user);
        if (origin == null || id == null) {
            states.clearState(user);
            return MessageBuilder.html(user, get(lang, Messages.SESSION_EXPIRED));
        }
        boolean note = state == BotState.WAITING_FOR_NOTE;
        Friend saved;
        try {
            if (text == null) throw new IllegalArgumentException();
            saved = (note ? friends.updateNote(user, id, text.strip())
                    : friends.updateUsername(user, id, text.strip().replaceFirst("^@", ""))).orElse(null);
        } catch (IllegalArgumentException invalid) {
            return MessageBuilder.html(user, get(lang, note ? "note_invalid" : "username_invalid"));
        }
        states.clearState(user);
        if (saved == null) return MessageBuilder.html(user, get(lang, Messages.SESSION_EXPIRED));
        var result = card(user, saved, lang, origin);
        return MessageBuilder.html(user, get(lang, "saved") + "\n" + result.text, result.markup);
    }

    private CallbackResult card(long user, Friend f, Lang lang, String origin) {
        String suffix = ":" + f.getId() + ":" + origin;
        var today = dates.todayFor(user);
        long days = ChronoUnit.DAYS.between(today, f.nextBirthday(today));
        String when = days == 0 ? get(lang, "card_today") : days == 1 ? get(lang, "card_tomorrow")
                : get(lang, "card_days", days, Messages.dayUnit(lang, days));
        String text = (days == 0 ? get(lang, "card_birthday") + "\n\n" : "") + FriendCards.summary(f, lang);
        if (days != 0) text += "\n🎈 " + when;
        if (f.hasYear()) text += (days == 0 ? "\n🎈 " : " · ") + get(lang, days == 0 ? "card_age" : "card_next_age",
                Messages.yearsRu(lang, f.getNextAge(today)));
        int mask = 0;
        if (!f.isNotifyEnabled()) text += "\n\n" + get(lang, "muted");
        else {
            mask = effectiveMask(user, f.getReminderMask());
            var selected = new java.util.StringJoiner(", ");
            for (var interval : ReminderInterval.values())
                if (interval.selected(mask))
                    selected.add(get(lang, "interval_" + interval.name()).toLowerCase(lang.locale()));
            text += "\n\n" + get(lang, "card_schedule") + " · " + selected;
        }
        var rows = new ArrayList<InlineKeyboardRow>();
        var chat = new InlineKeyboardRow();
        FriendCards.addChat(chat, f, lang);
        if (!chat.isEmpty()) rows.add(chat);
        if (days == 0 && ReminderInterval.TODAY.selected(mask) && journal.canSnooze(user, f.getId(), today))
            rows.add(new InlineKeyboardRow(button(get(lang, "snooze"), "SZ:pick:" + f.getId() + ":" + today.toEpochDay())));
        rows.add(new InlineKeyboardRow(button(get(lang, "change"), "FC:edit" + suffix),
                button(get(lang, f.isNotifyEnabled() ? "intervals" : "muted"), "FC:times" + suffix)));
        String back = origin.startsWith("BD_") ? "SZ:back:" + f.getId() + ":" + origin.substring(3) : origin;
        rows.add(back(lang, back));
        return new CallbackResult(text, InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    private int effectiveMask(long user, Integer individual) {
        return ReminderInterval.effective(individual, individual == null ? prefs.reminderMask(user) : null);
    }

    private CallbackResult intervals(long user, Friend f, Lang lang, String action, String suffix) {
        boolean global = f == null;
        Integer individual = global ? null : f.getReminderMask();
        String back = global ? "NAV:alerts" : "FC:open" + suffix;
        if (action.startsWith("s") || action.equals("reset")) {
            Integer mask = action.equals("reset") ? null : ReminderInterval.checked(Integer.parseInt(action.substring(1)));
            if (global) prefs.setReminderMask(user, mask);
            else {
                f = friends.updateIntervals(user, f.getId(), mask).orElse(null);
                if (f == null) return expired(lang);
            }
            return result(get(lang, "saved") + (global || f.isNotifyEnabled() ? "" : "\n" + get(lang, "muted")),
                    back(lang, back));
        }
        int mask = action.equals("times") ? effectiveMask(user, individual)
                : Integer.parseInt(action.substring(1));
        if (mask < 0 || mask > ReminderInterval.ALL) return expired(lang);
        String title = global ? get(lang, "all_intervals") : get(lang, "personal_intervals") + "\n" + HtmlEscaper.escape(f.getName());
        String help = !global && individual == null && action.equals("times") ? get(lang, "inherits") : get(lang, "multiple");
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (ReminderInterval option : ReminderInterval.values()) {
            String label = (option.selected(mask) ? "✅ " : "") + get(lang, "interval_" + option.name());
            rows.add(new InlineKeyboardRow(button(label, "FC:d" + (mask ^ option.bit) + suffix)));
        }
        if (!global) {
            rows.add(new InlineKeyboardRow(button(get(lang, "reset_intervals"), "FC:reset" + suffix)));
            if (!f.isNotifyEnabled()) rows.add(new InlineKeyboardRow(button(get(lang, "unmute"),
                    EditCallbackHandler.notificationAction(f.getId(), true))));
        }
        var nav = back(lang, back);
        if (mask != 0) nav.add(button(get(lang, "save"), "FC:s" + mask + suffix));
        rows.add(nav);
        return new CallbackResult("<b>" + title + "</b>\n\n" + (mask == 0 ? get(lang, "choose_one") : help),
                InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    private static InlineKeyboardRow back(Lang lang, String target) {
        return new InlineKeyboardRow(button(get(lang, Messages.MORE_BACK_BTN), target));
    }

    private static CallbackResult result(String text, InlineKeyboardRow... rows) {
        return new CallbackResult(text, InlineKeyboardMarkup.builder().keyboard(List.of(rows)).build());
    }

    private static CallbackResult expired(Lang lang) {
        return new CallbackResult(get(lang, Messages.SESSION_EXPIRED), null);
    }
}
