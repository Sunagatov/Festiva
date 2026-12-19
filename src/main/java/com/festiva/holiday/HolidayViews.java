package com.festiva.holiday;

import com.festiva.command.Navigation;
import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.FriendCards;
import com.festiva.holiday.HolidaySettings.Event;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.util.*;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.holiday.HolidayCalendar.*;
import static com.festiva.util.HtmlEscaper.escape;

public record HolidayViews(Lang lang, LocalDate today, HolidaySettings settings) {
    private static final int PAGE = 6;

    private String label(String key) { return Messages.get(lang, "holiday_" + key); }
    private String check(boolean on) { return on ? "✅ " : "▫️ "; }
    private InlineKeyboardRow row(String title, String action) {
        return new InlineKeyboardRow(button(title, "H:" + action));
    }
    private InlineKeyboardRow back(String action) { return row(Messages.get(lang, Messages.MORE_BACK_BTN), action); }

    private CallbackResult view(String text, List<InlineKeyboardRow> rows) {
        return new CallbackResult(text, InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    CallbackResult home() {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (String group : GROUPS) {
            long count = RULES.stream().filter(r -> r.belongsTo(group) && settings.enabled().contains(r.id())).count();
            rows.add(row(label(group) + (count == 0 ? "" : " · " + count), "cat:" + group + ":0"));
        }
        long enabledPersonal = settings.personal().keySet().stream().filter(settings.enabled()::contains).count();
        rows.add(row(label("personal") + " · " + enabledPersonal, "cat:personal:0"));
        rows.add(row(label("add"), "types"));
        rows.add(new InlineKeyboardRow(button(label("soon"), "H:cat:soon:0"), button(label("alerts"), "H:alerts")));
        rows.add(Navigation.back(lang, "NAV:events"));
        return view(label("intro"), rows);
    }

    CallbackResult category(String group, int page) {
        var rows = new ArrayList<InlineKeyboardRow>();
        var selection = group.equals("soon") ? settings.upcoming(today, lang) : inGroup(group);
        var events = selection.events();
        String text = "<b>" + label("title_" + group) + "</b>";
        if (!group.equals("soon")) {
            boolean personal = group.equals("personal");
            if (personal) rows.add(row(label("add"), "types"));
            else {
                var controls = new InlineKeyboardRow();
                if (events.stream().anyMatch(e -> !settings.enabled().contains(e.id())))
                    controls.add(button(label("enable_all"), "H:all:" + group));
                if (events.stream().anyMatch(e -> settings.enabled().contains(e.id())))
                    controls.add(button(label("disable_all"), "H:none:" + group));
                rows.add(controls);
                if (group.equals("islam")) text += "\n" + label("estimate");
                if (group.equals("work") || group.equals("main")) text += "\n" + label("shared");
            }
        }
        if (selection.invalidCount() > 0) text += "\n" + label("incomplete");
        else if (events.isEmpty()) text += "\n" + label("empty");
        // Disabling the last item on a page can shrink the upcoming list before Back.
        page = Math.min(page, Math.max(0, (events.size() - 1) / PAGE));
        String origin = ":H:cat:" + group + ":" + page;
        for (var e : slice(events, page)) {
            String status = group.equals("soon") ? "" : check(settings.enabled().contains(e.id()));
            rows.add(row(status + e.date().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM"))
                    + "  " + e.title(), "view:" + e.id() + origin));
        }
        navigation(rows, page, events.size(), "cat:" + group + ":");
        rows.add(group.equals("personal") ? Navigation.back(lang, "NAV:events") : back("home"));
        return view(text, rows);
    }

    private HolidaySettings.EventList inGroup(String group) {
        var ids = group.equals("personal") ? settings.personal().keySet().stream()
                : RULES.stream().filter(r -> r.belongsTo(group)).map(Rule::id);
        return settings.resolveEvents(ids.toList(), today, lang);
    }

    CallbackResult types() {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (String type : TYPES) rows.add(row(label(type), "new:" + type));
        rows.add(Navigation.back(lang, "NAV:add"));
        return view(label("choose"), rows);
    }

    CallbackResult input(String type, String id) {
        String text = "<b>" + label(type) + "</b>\n" + label("prompt");
        if (type.equals("custom")) text += "\n" + label("required");
        if (id != null) {
            var p = settings.personal().get(id);
            String value = "%02d.%02d".formatted(p.day(), p.month()) + (p.year() == null ? "" : ".%04d".formatted(p.year()))
                    + (p.name().isBlank() ? "" : " " + p.name());
            text += "\n\n" + label("current") + "\n<code>" + escape(value) + "</code>";
        }
        return view(text, List.of(back(id == null ? "types" : "view:" + id)));
    }

    CallbackResult alerts(String hour, String zone) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (int lead : List.of(7, 1, 0)) {
            boolean on = settings.leads().contains(lead);
            rows.add(row(check(on) + label("lead_" + lead), (on ? "drop:" : "lead:") + lead));
        }
        rows.add(Navigation.back(lang, "NAV:alerts"));
        return view("<b>" + label("alerts_title") + "</b>\n" + hour + " · " + escape(zone)
                + "\n" + label("timing"), rows);
    }

    private String eventTitle(Event event) {
        return "<b>" + escape(event.title()) + "</b>\n" + event.dateLabel(lang);
    }

    CallbackResult confirmRemoval(Event event, String token) {
        String suffix = event.id() + ":" + token;
        return view(eventTitle(event) + "\n\n" + label("confirm"),
                List.of(row(label("remove"), "delete:" + suffix), back("keep:" + suffix)));
    }

    CallbackResult detail(Event e, List<Friend> friends, String origin) {
        String title = eventTitle(e);
        boolean enabled = settings.enabled().contains(e.id());
        var linked = linked(e, friends);
        var rows = new ArrayList<InlineKeyboardRow>();
        String toggle = (enabled ? "off:" : "on:") + e.id() + (origin == null ? "" : ":" + origin);
        rows.add(row(label(enabled ? "off" : "on"), toggle));
        rows.add(row(label("people") + " · " + linked.size(), "people:" + e.id() + ":0"));
        if (!linked.isEmpty()) rows.add(row(label("show"), "show:" + e.id() + ":0"));
        if (e.group().equals("personal")) {
            rows.add(new InlineKeyboardRow(button(label("edit"), "H:edit:" + e.id()),
                    button(label("remove"), "H:confirm:" + e.id())));
            title += "\n" + label("annual");
        }
        if (e.group().equals("islam")) title += "\n" + label("estimate");
        if (enabled) title += "\n" + settings.leads().stream().sorted(Comparator.reverseOrder())
                .map(day -> label("lead_" + day)).collect(java.util.stream.Collectors.joining(" · "));
        rows.add(origin == null ? back("cat:" + e.group() + ":" + inGroup(e.group()).events().indexOf(e) / PAGE)
                : Navigation.back(lang, origin));
        rows.add(row(label("header"), "home"));
        return view(title + names(linked), rows);
    }

    private List<Friend> linked(Event event, List<Friend> friends) {
        Set<String> selected = settings.contacts().getOrDefault(event.id(), Set.of());
        return friends.stream().filter(FriendCards::selectable).filter(f -> selected.contains(f.getId())).toList();
    }

    private String names(List<Friend> people) {
        var text = new StringBuilder();
        for (var f : people.stream().limit(4).toList()) {
            text.append("\n").append(escape(f.getName()))
                    .append(MessageBuilder.relationshipSuffix(lang, f.getRelationship()));
        }
        if (people.size() > 4) text.append("\n+").append(people.size() - 4);
        return text.toString();
    }

    CallbackResult people(Event e, List<Friend> friends, int page, boolean select) {
        var chosen = settings.contacts().getOrDefault(e.id(), Set.of());
        List<Friend> people = select ? friends.stream().filter(FriendCards::selectable)
                .sorted(Comparator.comparing((Friend f) -> !suggested(e, f))
                        .thenComparing(Friend::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(Friend::getId))
                .toList() : linked(e, friends);
        var rows = new ArrayList<InlineKeyboardRow>();
        for (Friend f : slice(people, page)) {
            if (select) {
                boolean on = chosen.contains(f.getId());
                rows.add(row(check(on) + (f.getRelationship() == null ? "" : f.getRelationship().label(lang) + " · ") + FriendCards.label(f),
                        (on ? "-:" : "+:") + e.id() + ":" + f.getId() + ":" + page));
            } else rows.add(card(f));
        }
        navigation(rows, page, people.size(), (select ? "people:" : "show:") + e.id() + ":");
        rows.add(back("view:" + e.id()));
        return view("<b>" + escape(e.title()) + "</b>\n" + label(people.isEmpty() ? "no_contacts"
                : select ? "select" : "show"), rows);
    }

    // Suggestions only change ordering. The owner always chooses the contacts.
    private boolean suggested(Event event, Friend friend) {
        if (friend.getRelationship() == null) return false;
        return switch (friend.getRelationship()) {
            case MUM, STEPMUM -> event.id().equals("mother");
            case DAD, STEPDAD -> event.id().equals("father");
            case GRANDMOTHER, GRANDFATHER -> event.id().equals("grandparents");
            case SON, STEPSON -> event.id().equals("son");
            case DAUGHTER, STEPDAUGHTER -> event.id().equals("daughter");
            case BROTHER, SISTER -> event.id().equals("siblings");
            case TEACHER -> event.id().equals("teacher");
            case STUDENT -> event.id().equals("student");
            case COACH -> event.id().equals("coach");
            case FRIEND, BEST_FRIEND, CHILDHOOD_FRIEND, ONLINE_FRIEND -> event.id().equals("friendship");
            case PARTNER, HUSBAND, WIFE, FIANCE, FIANCEE -> event.id().equals("valentine");
            default -> false;
        };
    }

    private InlineKeyboardRow card(Friend f) {
        var row = new InlineKeyboardRow(button(FriendCards.label(f), FriendCards.open(f, FriendCards.LIST)));
        FriendCards.addChat(row, f, lang);
        return row;
    }

    public CallbackResult reminder(Event e, int lead, List<Friend> friends) {
        var people = linked(e, friends);
        String title = label("when_" + lead) + "\n<b>" + escape(e.title()) + "</b>\n" + e.dateLabel(lang);
        if (e.group().equals("islam")) title += "\n" + label("estimate");
        var rows = new ArrayList<InlineKeyboardRow>();
        if (people.size() == 1) rows.add(card(people.getFirst()));
        else if (!people.isEmpty()) rows.add(row(label("show"), "show:" + e.id() + ":0"));
        return new CallbackResult(title + names(people), rows.isEmpty() ? null :
                InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    private static <T> List<T> slice(List<T> values, int page) {
        if (page < 0 || page > Math.max(0, (values.size() - 1) / PAGE)) throw new IllegalArgumentException();
        return values.subList(page * PAGE, Math.min((page + 1) * PAGE, values.size()));
    }

    private void navigation(List<InlineKeyboardRow> rows, int page, int size, String prefix) {
        if (size <= PAGE) return;
        var nav = new InlineKeyboardRow();
        if (page > 0) nav.add(button("◀", "H:" + prefix + (page - 1)));
        nav.add(button((page + 1) + " / " + ((size + PAGE - 1) / PAGE), "BV:IGNORE"));
        if ((page + 1) * PAGE < size) nav.add(button("▶", "H:" + prefix + (page + 1)));
        rows.add(nav);
    }
}
