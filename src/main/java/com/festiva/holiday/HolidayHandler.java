package com.festiva.holiday;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.Set;

import static com.festiva.holiday.HolidayCalendar.*;

@Component
@RequiredArgsConstructor
public class HolidayHandler implements StatefulCommandHandler {
    private final UserPreferenceService preferences;
    private final UserStateService sessions;
    private final FriendService friends;

    @Override public String command() { return "/holidays"; }
    @Override public Set<BotState> handledStates() { return Set.of(BotState.WAITING_FOR_EVENT); }

    private HolidayViews views(long user, Lang lang) {
        return new HolidayViews(lang, LocalDate.now(ZoneId.of(preferences.getTimezone(user))), preferences.holidays(user));
    }

    @Override public SendMessage handle(Update update) {
        var message = update.getMessage();
        long user = message.getFrom().getId();
        var screen = views(user, preferences.getLanguage(user)).home();
        return MessageBuilder.html(message.getChatId(), screen.text, screen.markup);
    }

    @Override public SendMessage handleState(Update update) {
        var message = update.getMessage();
        long user = message.getFrom().getId();
        Lang lang = preferences.getLanguage(user);
        String pending = sessions.pendingEvent(user);
        var view = views(user, lang);
        var settings = view.settings();
        if (pending == null || !(TYPES.contains(pending) || settings.personal().containsKey(pending))) {
            sessions.clearState(user);
            return MessageBuilder.html(user, Messages.get(lang, "holiday_stale"));
        }
        boolean create = TYPES.contains(pending);
        String type = create ? pending : settings.personal().get(pending).type();
        String id = create ? new ObjectId().toHexString() : pending;
        try {
            var entry = HolidaySettings.Personal.parse(type, message.hasText() ? message.getText() : "");
            if (settings.personal().entrySet().stream().anyMatch(p -> !p.getKey().equals(id) && p.getValue().equals(entry)))
                return MessageBuilder.html(user, Messages.get(lang, "holiday_duplicate"));
            settings.personal().put(id, entry);
        } catch (IllegalArgumentException | DateTimeException invalid) {
            return MessageBuilder.html(user, Messages.get(lang, "holiday_invalid"));
        }
        sessions.clearState(user);
        if (!preferences.saveHolidays(user, settings)) return MessageBuilder.html(user, Messages.get(lang, "holiday_stale"));
        var screen = view.detail(resolve(id, settings, view.today(), lang), friends.getFriends(user), false);
        return MessageBuilder.html(user, screen.text, screen.markup);
    }

    public CallbackResult handle(String data, long user, Lang lang) {
        try {
            String[] parts = data.split(":", -1);
            String action = parts[1];
            int count = switch (action) {
                case "home", "alerts", "types" -> 2;
                case "cat", "people", "show" -> 4;
                case "view" -> parts.length == 7 && UpcomingEventsHandler.isPage(origin(parts)) ? 7 : 3;
                case "+", "-" -> 5;
                default -> 3;
            };
            if (!parts[0].equals("H") || parts.length != count || data.length() > 64) throw new IllegalArgumentException();
            var view = views(user, lang);
            if (sessions.getState(user) == BotState.WAITING_FOR_EVENT) sessions.clearState(user);
            return navigate(view, user, action, parts);
        } catch (IllegalArgumentException | IndexOutOfBoundsException | DateTimeException invalid) {
            return new CallbackResult(Messages.get(lang, "holiday_stale"), null);
        }
    }

    private CallbackResult navigate(HolidayViews view, long user, String action, String[] parts) {
        var settings = view.settings();
        String id = parts.length > 2 ? parts[2] : "";
        switch (action) {
            case "home": return view.home();
            case "types": return view.types();
            case "new":
                if (!TYPES.contains(id)) throw new IllegalArgumentException();
                sessions.clearState(user);
                sessions.beginEvent(user, id);
                return view.input(id, null);
            case "cat":
                if (!(GROUPS.contains(id) || id.equals("personal") || id.equals("soon"))) throw new IllegalArgumentException();
                return view.category(id, Integer.parseInt(parts[3]));
            case "all", "none":
                if (!GROUPS.contains(id)) throw new IllegalArgumentException();
                for (Rule rule : RULES) {
                    if (rule.belongsTo(id)) select(settings.enabled(), rule.id(), action.equals("all"));
                }
                save(user, settings);
                return view.category(id, 0);
            case "lead", "drop", "alerts":
                if (!action.equals("alerts")) {
                    if (!Set.of("0", "1", "7").contains(id)) throw new IllegalArgumentException();
                    if (action.equals("drop") && settings.leads().size() == 1) return alerts(user, view);
                    select(settings.leads(), Integer.parseInt(id), action.equals("lead"));
                    save(user, settings);
                }
                return alerts(user, view);
        }
        var e = resolve(id, settings, view.today(), view.lang());
        switch (action) {
            case "edit", "confirm", "delete" -> {
                if (!settings.personal().containsKey(id)) throw new IllegalArgumentException();
                if (action.equals("edit")) {
                    sessions.clearState(user);
                    sessions.beginEvent(user, id);
                    return view.input(settings.personal().get(id).type(), id);
                }
                if (action.equals("confirm")) return view.detail(e, java.util.List.of(), true);
                settings.personal().remove(id);
                settings.enabled().remove(id);
                settings.contacts().remove(id);
                save(user, settings);
                return view.category("personal", 0);
            }
            case "people", "show" -> {
                return view.people(e, friends.getFriends(user), Integer.parseInt(parts[3]), action.equals("people"));
            }
            case "+", "-" -> {
                var available = friends.getFriends(user);
                if (available.stream().noneMatch(f -> parts[3].equals(f.getId()))) throw new IllegalArgumentException();
                var ids = settings.contacts().computeIfAbsent(id, ignored -> new LinkedHashSet<>());
                select(ids, parts[3], action.equals("+"));
                var screen = view.people(e, available, Integer.parseInt(parts[4]), true);
                save(user, settings);
                return screen;
            }
            case "on", "off" -> {
                select(settings.enabled(), id, action.equals("on"));
                save(user, settings);
            }
            case "view" -> { }
            default -> throw new IllegalArgumentException();
        }
        String origin = parts.length == 7 ? origin(parts) : null;
        return view.detail(e, friends.getFriends(user), false, origin);
    }

    private static String origin(String[] parts) {
        return String.join(":", parts[3], parts[4], parts[5], parts[6]);
    }

    private CallbackResult alerts(long user, HolidayViews view) {
        return view.alerts("%02d:00".formatted(preferences.getNotifyHour(user)), preferences.getTimezone(user));
    }

    private static <T> void select(Set<T> values, T item, boolean enabled) {
        if (enabled) values.add(item);
        else values.remove(item);
    }

    private void save(long user, HolidaySettings settings) {
        if (!preferences.saveHolidays(user, settings)) throw new IllegalArgumentException();
    }
}
