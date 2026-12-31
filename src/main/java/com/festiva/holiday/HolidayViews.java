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
    private static final int PAGE = 8;

    private String label(String key) { return Messages.get(lang, "holiday_" + key); }
    private String check(boolean on) { return on ? "✅ " : "⬜ "; }
    private InlineKeyboardRow row(String title, String action) {
        return new InlineKeyboardRow(button(title, "H:" + action));
    }
    private InlineKeyboardRow back(String action) { return row(Messages.get(lang, Messages.MORE_BACK_BTN), action); }

    private CallbackResult view(String text, List<InlineKeyboardRow> rows) {
        return new CallbackResult(text, InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    CallbackResult home() {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (String group : GROUPS) rows.add(categoryButton(group, false));
        long enabledPersonal = settings.personal().keySet().stream().filter(settings.enabled()::contains).count();
        rows.add(row(label("personal") + " · " + enabledPersonal, "cat:personal:0"));
        rows.add(row(label("add"), "types"));
        rows.add(row(label("configure"), "manage"));
        rows.add(new InlineKeyboardRow(button(label("soon"), "H:cat:soon:0"), button(label("alerts"), "H:alerts")));
        rows.add(Navigation.back(lang, "NAV:events"));
        return view(label("intro"), rows);
    }

    CallbackResult manage(int fallback, String zone, String backTo) {
        var rows = new ArrayList<InlineKeyboardRow>();
        rows.add(row(label(settings.isPaused() ? "resume" : "pause"), settings.isPaused() ? "resume" : "pause"));
        for (String group : GROUPS) rows.add(categoryButton(group, true));
        rows.add(row(label("personal") + " · " + settings.personal().keySet().stream().filter(settings.enabled()::contains).count()
                + "/" + settings.personal().size(), "group:personal:0"));
        rows.add(row(label("alerts"), "alerts"));
        rows.add(Navigation.back(lang, backTo));
        long selected = RULES.stream().filter(rule -> settings.enabled().contains(rule.id())).count();
        String summary = Messages.get(lang, "holiday_summary", selected, RULES.size(),
                settings.effectiveHour(fallback), escape(zone));
        return view(summary + (settings.isPaused() ? "\n" + label("paused") : ""), rows);
    }

    private InlineKeyboardRow categoryButton(String group, boolean quick) {
        var rules = RULES.stream().filter(r -> r.belongsTo(group)).toList();
        long count = rules.stream().filter(r -> settings.enabled().contains(r.id())).count();
        return row(label(group) + " · " + count + "/" + rules.size(), (quick ? "group:" : "cat:") + group + ":0");
    }

    private CallbackResult britain(boolean quick) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (String group : BritishHolidays.GROUPS) rows.add(categoryButton(group, quick));
        rows.add(new InlineKeyboardRow(button(label("enable_all"), quick ? "H:enable:british" : "H:all:british"),
                button(label("disable_all"), quick ? "H:disable:british" : "H:none:british")));
        rows.add(back(quick ? "manage" : "home"));
        return view("<b>" + label("title_british") + "</b>\n" + label("uk_hint")
                + (settings.isPaused() ? "\n" + label("paused") : ""), rows);
    }

    private String shortDate(Event event) {
        String pattern = event.date().isAfter(today.plusYears(1)) ? "dd.MM.yyyy" : "dd.MM";
        return event.date().format(java.time.format.DateTimeFormatter.ofPattern(pattern, lang.locale()));
    }

    CallbackResult group(String group, int page) {
        if (group.equals("british")) return britain(true);
        var selection = inGroup(group);
        var events = selection.events();
        page = currentPage(events.size(), page);
        var rows = new ArrayList<InlineKeyboardRow>();
        long selected = events.stream().filter(e -> settings.enabled().contains(e.id())).count();
        String title = "<b>" + label("title_" + group) + "</b>\n"
                + Messages.get(lang, "holiday_tap", selected, events.size());
        if (selection.invalidCount() > 0) title += "\n" + label("incomplete");
        if (settings.isPaused()) title += "\n" + label("paused");
        if (BritishHolidays.GROUPS.contains(group)) title += "\n" + label("uk_hint");
        if (group.equals("islam")) title += "\n" + label("estimate");
        if (!group.equals("personal") && !BritishHolidays.GROUPS.contains(group)) title += "\n" + label("shared");
        for (var event : slice(events, page)) {
            boolean on = settings.enabled().contains(event.id());
            String date = shortDate(event);
            rows.add(row(check(on) + date + "  " + event.title(),
                    (on ? "unset:" : "set:") + group + ":" + page + ":" + event.id()));
        }
        navigation(rows, page, events.size(), "group:" + group + ":");
        if (!events.isEmpty()) {
            var bulk = new InlineKeyboardRow();
            if (selected < events.size()) bulk.add(button(label("enable_all"), "H:enable:" + group + ":" + page));
            if (selected > 0) bulk.add(button(label("disable_all"), "H:disable:" + group + ":" + page));
            rows.add(bulk);
        }
        rows.add(row(label("details"), "cat:" + group + ":" + page));
        rows.add(back(BritishHolidays.GROUPS.contains(group) ? "group:british:0" : "manage"));
        return view(title, rows);
    }

    CallbackResult hours(int fallback) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (int start = 0; start < 24; start += 4) {
            var row = new InlineKeyboardRow();
            for (int hour = start; hour < start + 4; hour++) {
                String label = (settings.effectiveHour(fallback) == hour ? "✅ " : "") + "%02d:00".formatted(hour);
                row.add(button(label, "H:hour:" + hour));
            }
            rows.add(row);
        }
        rows.add(row(Messages.get(lang, "holiday_follow", fallback), "hour:default"));
        rows.add(back("alerts"));
        return view(label("clock"), rows);
    }

    CallbackResult category(String group, int page) {
        if (group.equals("british")) return britain(false);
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
                    controls.add(button(label("enable_all"), "H:all:" + group + ":" + page));
                if (events.stream().anyMatch(e -> settings.enabled().contains(e.id())))
                    controls.add(button(label("disable_all"), "H:none:" + group + ":" + page));
                rows.add(controls);
                if (BritishHolidays.GROUPS.contains(group)) text += "\n" + label("uk_hint");
                if (group.equals("islam")) text += "\n" + label("estimate");
                if (group.equals("work") || group.equals("main")) text += "\n" + label("shared");
            }
        }
        if (selection.invalidCount() > 0) text += "\n" + label("incomplete");
        else if (events.isEmpty()) text += "\n" + label("empty");
        // Disabling the last item on a page can shrink the upcoming list before Back.
        page = currentPage(events.size(), page);
        String origin = ":H:cat:" + group + ":" + page;
        for (var e : slice(events, page)) {
            String status = group.equals("soon") ? "" : check(settings.enabled().contains(e.id()));
            rows.add(row(status + shortDate(e)
                    + "  " + e.title(), "view:" + e.id() + origin));
        }
        navigation(rows, page, events.size(), "cat:" + group + ":");
        rows.add(group.equals("personal") ? Navigation.back(lang, "NAV:events") : back(BritishHolidays.GROUPS.contains(group) ? "cat:british:0" : "home"));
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
        for (int lead : HolidaySettings.INTERVALS) {
            boolean on = settings.leads().contains(lead);
            rows.add(row(check(on) + label("lead_" + lead), (on ? "drop:" : "lead:") + lead));
        }
        rows.add(row(label("clock") + " · " + hour, "hours"));
        rows.add(back("manage"));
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
        if (settings.isPaused()) title += "\n" + label("paused");
        if (enabled) title += "\n" + settings.selectedLeads().reversed().stream()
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
                    .append(MessageBuilder.relationshipSuffix(lang, f));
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
        page = currentPage(people.size(), page);
        var rows = new ArrayList<InlineKeyboardRow>();
        for (Friend f : slice(people, page)) {
            if (select) {
                boolean on = chosen.contains(f.getId());
                rows.add(row(check(on) + (f.getRelationship() == null ? "" : f.relationshipLabel(lang) + " · ") + FriendCards.label(f),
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
            case MUM, STEPMUM -> event.id().equals("mother") || event.id().equals("ukmother");
            case DAD, STEPDAD -> event.id().equals("father") || event.id().equals("ukfather");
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

    public CallbackResult reminders(List<Event> events, int lead, List<Friend> friends) {
        if (events.size() == 1) return reminder(events.getFirst(), lead, friends);
        var text = new StringBuilder(label("when_" + lead)).append(" · ").append(events.getFirst().dateLabel(lang));
        var rows = new ArrayList<InlineKeyboardRow>();
        for (var event : events) {
            text.append("\n• ").append(escape(event.title()));
            int count = linked(event, friends).size();
            if (count > 0) rows.add(row("👥 " + event.title() + " · " + count, "show:" + event.id() + ":0"));
        }
        if (events.stream().anyMatch(event -> event.group().equals("islam"))) text.append("\n").append(label("estimate"));
        rows.add(row(label("configure"), "manage"));
        return view(text.toString(), rows);
    }

    private CallbackResult reminder(Event e, int lead, List<Friend> friends) {
        var people = linked(e, friends);
        String title = label("when_" + lead) + "\n<b>" + escape(e.title()) + "</b>\n" + e.dateLabel(lang);
        if (e.group().equals("islam")) title += "\n" + label("estimate");
        var rows = new ArrayList<InlineKeyboardRow>();
        if (people.size() == 1) rows.add(card(people.getFirst()));
        else if (!people.isEmpty()) rows.add(row(label("show"), "show:" + e.id() + ":0"));
        return new CallbackResult(title + names(people), rows.isEmpty() ? null :
                InlineKeyboardMarkup.builder().keyboard(rows).build());
    }

    static int currentPage(int size, int page) {
        if (page < 0) throw new IllegalArgumentException();
        return Math.min(page, Math.max(0, (size - 1) / PAGE));
    }

    private static <T> List<T> slice(List<T> values, int page) {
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
