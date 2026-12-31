package com.festiva.notification;

import com.festiva.bot.CallbackResult;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.FriendCards;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.i18n.Messages.get;

@Component
@RequiredArgsConstructor
public class SnoozeHandler {
    private final FriendService friends;
    private final UserPreferenceService preferences;
    private final ReminderJournal journal;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    static InlineKeyboardMarkup actions(Friend friend, Lang lang, LocalDate today, boolean allowSnooze) {
        if (!FriendCards.selectable(friend)) return null;
        var row = new InlineKeyboardRow();
        FriendCards.addChat(row, friend, lang);
        row.add(button(get(lang, "card"), FriendCards.open(friend, allowSnooze ? "BD_" + today.toEpochDay() : FriendCards.LIST)));
        var rows = new ArrayList<>(List.of(row));
        if (allowSnooze) {
            String suffix = ":" + friend.getId() + ":" + today.toEpochDay();
            rows.add(new InlineKeyboardRow(button(get(lang, "snooze"), "SZ:pick" + suffix)));
            rows.add(new InlineKeyboardRow(button(get(lang, "congratulated"), "SZ:done" + suffix)));
        }
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    public CallbackResult handle(String data, long user, Lang lang) {
        return handle(data, user, lang, Instant.now());
    }

    CallbackResult handle(String data, long user, Lang lang, Instant now) {
        String[] p = data.split(":", -1);
        if (p.length != 4) return expired(lang);
        Friend friend = friends.findOwnedFriend(p[2], user).orElse(null);
        if (friend == null || !FriendCards.selectable(friend) || !friend.isNotifyEnabled()) return expired(lang);
        try {
            var local = now.atZone(ZoneId.of(preferences.getTimezone(user)));
            var today = local.toLocalDate();
            if (!Long.toString(today.toEpochDay()).equals(p[3]) || !friend.nextBirthday(today).equals(today))
                return expired(lang);
            String parent = ReminderJournal.occurrence(user, friend.getId(), today, 0);
            var card = actions(friend, lang, today, false);
            String name = HtmlEscaper.escape(friend.getName());
            if ("done".equals(p[1]))
                return journal.congratulated(parent) ? new CallbackResult(get(lang, "done", name), card) : expired(lang);
            Integer personal = friend.getReminderMask();
            int mask = ReminderInterval.effective(personal, personal == null ? preferences.reminderMask(user) : null);
            if (!ReminderInterval.TODAY.selected(mask)) return expired(lang);
            if (("pick".equals(p[1]) || "back".equals(p[1])) && !journal.canSnooze(user, friend.getId(), today))
                return expired(lang);
            if ("pick".equals(p[1])) {
                var rows = new ArrayList<InlineKeyboardRow>();
                // Offer exact local times on the existing UTC quarter-hour ticks. Never wake up early.
                var next = Instant.ofEpochSecond(Math.ceilDiv(now.getEpochSecond() + (now.getNano() > 0 ? 1 : 0), 900L) * 900);
                var evening = today.atTime(18, 0).atZone(local.getZone());
                for (var target : List.of(next.plusSeconds(3600).atZone(local.getZone()),
                        next.plusSeconds(10800).atZone(local.getZone()), evening).stream().distinct().sorted().toList()) {
                    if (!today.equals(target.toLocalDate()) || !target.isAfter(local)) continue;
                    rows.add(new InlineKeyboardRow(button(TIME.format(target),
                            "SZ:" + target.toEpochSecond() + ":" + friend.getId() + ":" + p[3])));
                }
                if (rows.isEmpty()) return new CallbackResult(get(lang, "too_late"), card);
                rows.add(new InlineKeyboardRow(button(get(lang, "congratulated"), "SZ:done:" + p[2] + ":" + p[3])));
                rows.add(new InlineKeyboardRow(button(get(lang, Messages.MORE_BACK_BTN), "SZ:back:" + p[2] + ":" + p[3])));
                return new CallbackResult(get(lang, "snooze_choose", name),
                        InlineKeyboardMarkup.builder().keyboard(rows).build());
            }
            if ("back".equals(p[1])) return new CallbackResult(get(lang, "birthday_today", name),
                    actions(friend, lang, today, true));
            long seconds = Long.parseLong(p[1]);
            var target = Instant.ofEpochSecond(seconds).atZone(local.getZone());
            if (seconds % 900 != 0 || !target.isAfter(local) || !today.equals(target.toLocalDate())
                    || !journal.snooze(parent, target.toInstant())) return expired(lang);
            var rows = new ArrayList<>(card.getKeyboard());
            rows.add(new InlineKeyboardRow(button(get(lang, "congratulated"), "SZ:done:" + p[2] + ":" + p[3])));
            return new CallbackResult(get(lang, "snoozed", name, TIME.format(target)),
                    InlineKeyboardMarkup.builder().keyboard(rows).build());
        } catch (DateTimeException | IllegalArgumentException invalid) {
            return expired(lang);
        }
    }

    private CallbackResult expired(Lang lang) {
        return new CallbackResult(get(lang, Messages.SESSION_EXPIRED), null);
    }
}
