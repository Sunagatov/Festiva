package com.festiva.holiday;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.time.DateTimeException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static com.festiva.holiday.HolidayCalendar.*;

@Component
@RequiredArgsConstructor
public class HolidayHandler implements StatefulCommandHandler {
    private final UserPreferenceService preferences;
    private final UserStateService sessions;
    private final FriendService friends;
    private final UserDateService dates;

    @Override public String command() { return "/holidays"; }
    @Override public Set<BotState> handledStates() { return Set.of(BotState.WAITING_FOR_EVENT); }

    private HolidayViews views(long user, Lang lang) {
        return new HolidayViews(lang, dates.todayFor(user), preferences.holidays(user));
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
            if (create) settings.enabled().add(id);
        } catch (IllegalArgumentException | DateTimeException invalid) {
            return MessageBuilder.html(user, Messages.get(lang, "holiday_invalid"));
        }
        sessions.clearState(user);
        if (!preferences.saveHolidays(user, settings)) return MessageBuilder.html(user, Messages.get(lang, "holiday_stale"));
        var screen = view.detail(resolve(id, settings, view.today(), lang), friends.getFriends(user), null);
        return MessageBuilder.html(user, screen.text, screen.markup);
    }

    public CallbackResult handle(String data, long user, Lang lang) {
        try {
            String[] parts = data.split(":", -1);
            if (parts.length < 2 || !parts[0].equals("H") || data.length() > 64) throw new IllegalArgumentException();
            String action = parts[1];
            int count = switch (action) {
                case "home", "alerts", "types", "manage", "settings", "pause", "resume", "hours" -> 2;
                case "cat", "people", "show", "delete", "keep", "group", "setup", "apply" -> 4;
                case "view", "on", "off" -> parts.length == 7 && validOrigin(parts) ? 7 : 3;
                case "+", "-", "set", "unset" -> 5;
                case "all", "none", "enable", "disable" -> parts.length == 4 && parts[3].matches("[0-9]{1,4}") ? 4 : 3;
                default -> 3;
            };
            if (parts.length != count) throw new IllegalArgumentException();
            var view = views(user, lang);
            // Rejected actions must leave the current input prompt intact.
            var result = navigate(view, user, action, parts);
            if (!action.equals("new") && !action.equals("edit")
                    && sessions.getState(user) == BotState.WAITING_FOR_EVENT) {
                sessions.clearState(user);
            }
            return result;
        } catch (IllegalArgumentException | IndexOutOfBoundsException | DateTimeException invalid) {
            return new CallbackResult(Messages.get(lang, "holiday_stale"), null);
        }
    }

    private CallbackResult navigate(HolidayViews view, long user, String action, String[] parts) {
        var settings = view.settings();
        String id = parts.length > 2 ? parts[2] : "";
        switch (action) {
            case "home": return view.home();
            case "setup", "apply":
                int mask = HolidaySetup.validate(settings, id, parts[3]);
                if (action.equals("setup")) return HolidaySetup.choices(id, view.lang(), mask);
                HolidaySetup.apply(settings, mask);
                save(user, settings);
                if (mask == 0) return com.festiva.command.Navigation.menu("NAV:home", view.lang());
                return manage(user, view, "NAV:home");
            case "settings": return manage(user, view, "MORE_SETTINGS");
            case "manage": return manage(user, view, "NAV:events");
            case "pause", "resume":
                var changed = settings.withTiming(action.equals("pause"), settings.hour());
                save(user, changed);
                return manage(user, new HolidayViews(view.lang(), view.today(), changed), "NAV:events");
            case "hours": return view.hours(preferences.getNotifyHour(user));
            case "hour":
                if (!id.equals("default") && !id.matches("[0-9]|1[0-9]|2[0-3]")) throw new IllegalArgumentException();
                var timed = settings.withTiming(settings.isPaused(), id.equals("default") ? null : Integer.valueOf(id));
                save(user, timed);
                return alerts(user, new HolidayViews(view.lang(), view.today(), timed));
            case "group", "set", "unset":
                if (!calendarGroup(id) && !id.equals("personal")) throw new IllegalArgumentException();
                if (!parts[3].matches("[0-9]{1,4}")) throw new IllegalArgumentException();
                if (!action.equals("group")) {
                    boolean valid = id.equals("personal") ? settings.personal().containsKey(parts[4])
                            : RULES.stream().anyMatch(r -> r.id().equals(parts[4]) && r.belongsTo(id));
                    if (!valid) throw new IllegalArgumentException();
                    select(settings.enabled(), parts[4], action.equals("set"));
                    save(user, settings);
                }
                return view.group(id, Integer.parseInt(parts[3]));
            case "types": return view.types();
            case "new":
                if (!TYPES.contains(id)) throw new IllegalArgumentException();
                sessions.clearState(user);
                sessions.beginEvent(user, id);
                return view.input(id, null);
            case "cat":
                if (!isCategory(id)) throw new IllegalArgumentException();
                return view.category(id, Integer.parseInt(parts[3]));
            case "all", "none", "enable", "disable":
                boolean quick = action.equals("enable") || action.equals("disable");
                boolean enable = action.equals("all") || action.equals("enable");
                if (id.equals("personal") && quick) {
                    settings.personal().keySet().forEach(key -> select(settings.enabled(), key, enable));
                } else {
                    if (!calendarGroup(id)) throw new IllegalArgumentException();
                    for (Rule rule : RULES) {
                        if (rule.belongsTo(id)) select(settings.enabled(), rule.id(), enable);
                    }
                }
                save(user, settings);
                int page = parts.length == 4 ? Integer.parseInt(parts[3]) : 0;
                return quick ? view.group(id, page) : view.category(id, page);
            case "lead", "drop", "alerts":
                if (!action.equals("alerts")) {
                    if (!HolidaySettings.INTERVALS.contains(Integer.valueOf(id))) throw new IllegalArgumentException();
                    if (action.equals("drop") && settings.selectedLeads().size() <= 1) return alerts(user, view);
                    select(settings.leads(), Integer.parseInt(id), action.equals("lead"));
                    save(user, settings);
                }
                return alerts(user, view);
        }
        var e = resolve(id, settings, view.today(), view.lang());
        switch (action) {
            case "edit", "confirm", "delete", "keep" -> {
                if (!settings.personal().containsKey(id)) throw new IllegalArgumentException();
                if (action.equals("edit")) {
                    sessions.clearState(user);
                    sessions.beginEvent(user, id);
                    return view.input(settings.personal().get(id).type(), id);
                }
                String target = "H:delete:" + id;
                if (action.equals("confirm")) return view.confirmRemoval(e, sessions.beginRemoval(user, target));
                if (!sessions.consumeRemoval(user, target, parts[3])) throw new IllegalArgumentException();
                if (action.equals("keep")) return view.detail(e, friends.getFriends(user), null);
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
                var owned = available.stream().map(Friend::getId).collect(Collectors.toSet());
                int page = Integer.parseInt(parts[4]);
                // Browsing may move back a page. Never apply a write from a vanished page.
                if (!owned.contains(parts[3]) || HolidayViews.currentPage(owned.size(), page) != page)
                    throw new IllegalArgumentException();
                var ids = settings.contacts().computeIfAbsent(id, ignored -> new LinkedHashSet<>());
                ids.retainAll(owned);
                select(ids, parts[3], action.equals("+"));
                if (ids.isEmpty()) settings.contacts().remove(id);
                var screen = view.people(e, available, page, true);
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
        return view.detail(e, friends.getFriends(user), origin);
    }

    private static boolean calendarGroup(String group) {
        return GROUPS.contains(group) || BritishHolidays.GROUPS.contains(group);
    }

    private static boolean isCategory(String group) {
        return calendarGroup(group) || group.equals("personal") || group.equals("soon");
    }

    // Only a read-only screen can be embedded as the Back button.
    private static boolean validOrigin(String[] parts) {
        return UpcomingEventsHandler.isPage(origin(parts))
                || (parts[3].equals("H") && parts[4].equals("cat") && isCategory(parts[5])
                && parts[6].matches("[0-9]{1,4}"));
    }

    private static String origin(String[] parts) {
        return String.join(":", parts[3], parts[4], parts[5], parts[6]);
    }

    private CallbackResult manage(long user, HolidayViews view, String back) {
        return view.manage(preferences.getNotifyHour(user), preferences.getTimezone(user), back);
    }

    private CallbackResult alerts(long user, HolidayViews view) {
        return view.alerts("%02d:00".formatted(view.settings().effectiveHour(preferences.getNotifyHour(user))), preferences.getTimezone(user));
    }

    private static <T> void select(Set<T> values, T item, boolean enabled) {
        if (enabled) values.add(item);
        else values.remove(item);
    }

    private void save(long user, HolidaySettings settings) {
        if (!preferences.saveHolidays(user, settings)) throw new IllegalArgumentException();
    }
}
