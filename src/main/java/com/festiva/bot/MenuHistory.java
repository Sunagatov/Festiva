package com.festiva.bot;

import com.festiva.command.Navigation;
import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.command.handler.SettingsCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/** Keep navigation local to a Telegram message. Store routes, never a replayable write or a rendered card. */
final class MenuHistory {
    private record Key(long owner, int message) {}
    private record Screen(List<String> path, Set<String> buttons, String search, boolean exclusive) {}
    private final Cache<Key, Screen> screens = cache();
    private final Cache<Long, Key> prompts = cache();

    private static <K, V> Cache<K, V> cache() {
        return Caffeine.newBuilder().maximumSize(4096).expireAfterAccess(Duration.ofHours(1)).build();
    }

    // Only these read routes can become Back destinations. Confirmation tokens stay with their own handlers.
    private static final Pattern VIEW = Pattern.compile(
            "NAV:(home|events|add|files|import|data|alerts|month|list|zone)|MORE_(BACK|SEARCH|SETTINGS|BROWSE|JUBILEE|MISSED|STATS|EDIT|REMOVE|IMPORT)"
            + "|H:(home|settings|manage|alerts|types|hours|(cat|group|people|show|view):.+)"
            + "|FC:(open|edit|note):.+|EDIT_[a-f0-9]{24}|(EDIT|REMOVE|TODAY|SEARCH|JUBILEE)_PAGE_[0-9]+"
            + "|LIST_(SORT|PAGE)_(NAME|DATE)_[0-9]+|UPCOMING_(DAYS|PAGE)_[0-9_]+|UP:.+|MONTH_.+|BPL_.+"
            + "|BV:[A-Z_]+:[^:]+:[0-9]+:[0-9]+");

    private static final Pattern FORM = Pattern.compile("DATE_.*|RELATIONSHIP_.*|EDIT_REL_.*|ADD_DATE_BACK|CUSTOM_BACK");
    private static final Pattern REMOVAL = Pattern.compile("(CONFIRM|CANCEL)_(DELETE_ACCOUNT|REMOVE).*|H:(delete|keep):.*");
    private static final Pattern PREVIEW = Pattern.compile("ICS_(CONFIRM|CANCEL).*|QA:.*");
    private static final Pattern EDIT = Pattern.compile("FC:edit:.*|EDIT_[a-f0-9]{24}");
    private static final Pattern LIST = Pattern.compile("LIST_.*|NAV:list|BV:LIST:[^:]+:[0-9]+:[0-9]+");

    boolean stale(long user, int message, String action) {
        var key = new Key(user, message);
        Screen screen = screens.getIfPresent(key);
        if (screen == null) {
            // Preview tokens can survive a restart. Never let an unknown older button
            // abandon a newer prompt before its handler can validate the token.
            if (PREVIEW.matcher(action).matches()) return differentPrompt(user, message);
            return FORM.matcher(action).matches() || REMOVAL.matcher(action).matches()
                    || action.startsWith("FC:erase:") || action.startsWith("FC:unlink:")
                    || action.contains("SEARCH_PAGE_");
        }
        if (screen.exclusive && !key.equals(prompts.getIfPresent(user))) return true;
        return !screen.buttons.contains(action);
    }

    void forget(long user) {
        prompts.invalidate(user);
        screens.asMap().keySet().removeIf(key -> key.owner == user);
    }

    boolean differentPrompt(long user, int message) {
        var active = prompts.getIfPresent(user);
        return active != null && active.message != message;
    }

    String search(long user, int message) {
        var screen = screens.getIfPresent(new Key(user, message));
        return screen == null ? null : screen.search;
    }

    private static String group(String route) {
        if (LIST.matcher(route).matches()) return "list";
        if (route.startsWith("UP:")) return "upcoming";
        if (route.startsWith("UPCOMING_") || route.startsWith("BV:UPCOMING:")) return "birthdays";
        if (route.startsWith("MONTH_") || route.startsWith("BV:MONTH:")) return "month";
        if (route.matches("H:(cat|group|people|show):.*")) return route.substring(0, route.lastIndexOf(':'));
        if (route.equals("MORE_EDIT") || route.startsWith("EDIT_PAGE_")) return "edit-picker";
        if (route.equals("MORE_REMOVE") || route.startsWith("REMOVE_PAGE_")) return "remove-picker";
        if (route.startsWith("BV:")) return route.split(":")[1];
        if (route.contains("_PAGE_")) return route.split("_PAGE_")[0];
        return route;
    }

    static List<String> advance(List<String> previous, String action) {
        // A successful removal makes all card and edit routes for this record obsolete.
        if (action.startsWith("CONFIRM_REMOVE_")) return List.of();
        if (action.equals("NAV:home")) return List.of(action);
        if (!VIEW.matcher(action).matches()) return previous;
        int end = previous.lastIndexOf(action);
        if (end >= 0) return previous.subList(0, end + 1);
        var path = new ArrayList<>(previous);
        if (!path.isEmpty() && group(action).equals(group(path.getLast()))) path.removeLast();
        if (path.size() == 16) path.removeFirst();
        path.add(action);
        return List.copyOf(path);
    }

    private static void back(InlineKeyboardMarkup markup, Lang lang, String target, boolean add) {
        if (markup == null || target == null) return;
        for (var row : markup.getKeyboard()) {
            for (var button : row) {
                if (!button.getText().equals(Messages.get(lang, Messages.MORE_BACK_BTN))) continue;
                button.setCallbackData(target);
                return;
            }
        }
        if (add) {
            var rows = new ArrayList<>(markup.getKeyboard());
            rows.add(Navigation.back(lang, target));
            markup.setKeyboard(rows);
        }
    }

    private static String parent(List<String> path) {
        return path.size() < 2 ? null : path.get(path.size() - 2);
    }

    private static String current(List<String> path) {
        return path.isEmpty() ? null : path.getLast();
    }

    private static String editMenu(List<String> path) {
        return path.reversed().stream().filter(s -> EDIT.matcher(s).matches()).findFirst().orElse(null);
    }

    List<String> callback(long user, int message, String action, InlineKeyboardMarkup markup, Lang lang) {
        var screen = screens.getIfPresent(new Key(user, message));
        var previous = screen == null ? List.<String>of() : screen.path;
        // Saving a city or hour renders Settings. Never put a write on the Back stack.
        if (markup != null && (action.startsWith(SettingsCommandHandler.SETTINGS_HOUR_PREFIX)
                || (action.startsWith(SettingsCommandHandler.SETTINGS_TZ_PREFIX)
                && !action.startsWith(SettingsCommandHandler.SETTINGS_TZ_REGION_PREFIX)))) {
            action = MoreCommandHandler.CALLBACK_SETTINGS;
        }
        var path = advance(previous, action);
        String here = current(path);
        if (here == null || markup == null) return path;
        if (action.equals("MORE_EXPORT") && markup.getKeyboard().stream().flatMap(List::stream)
                .anyMatch(b -> "NAV:files".equals(b.getCallbackData()))) return path;
        if (action.startsWith("CANCEL_DELETE_ACCOUNT:")) back(markup, lang, here, true);
        if (action.equals(here) || action.matches("H:(pause|resume|(set|unset|on|off|all|none|enable|disable|lead|drop|keep|[+-]):.*)")) {
            // The dialog for a new note is an input prompt, not a saved note.
            if (action.startsWith("FC:note:") && markup.getKeyboard().stream().flatMap(List::stream)
                    .map(InlineKeyboardButton::getCallbackData).filter(Objects::nonNull)
                    .noneMatch(s -> s.startsWith("FC:input:"))) return previous;
            back(markup, lang, parent(path), LIST.matcher(here).matches());
        } else if (action.startsWith("H:hour:") && here.equals("H:hours")) {
            path = path.subList(0, path.size() - 1);
            back(markup, lang, parent(path), false);
        } else if (action.matches("H:(new|edit):.*|BULK_.*|ACTION_ADD|NAV:birthday|MORE_EXPORT|SZ:pick:.*|FC:(user|input):.*")) {
            back(markup, lang, here, true);
        } else if (action.startsWith("EDIT_FIELD_NOTIFY_") && here.startsWith("FC:open:")) {
            back(markup, lang, here, true);
        } else if (action.startsWith("EDIT_FIELD_") || action.startsWith("EDIT_REL_") || action.equals("CUSTOM_BACK")
                || action.startsWith("DATE_") || action.startsWith("CANCEL_REMOVE_")) {
            String edit = editMenu(path);
            boolean nested = markup.getKeyboard().stream().flatMap(List::stream).map(InlineKeyboardButton::getCallbackData)
                    .filter(Objects::nonNull).anyMatch(s -> s.startsWith("DATE_BACK_") || s.equals("CUSTOM_BACK")
                            || s.equals("EDIT_REL_NAV:HOME"));
            if (!nested && (edit != null || action.startsWith("CANCEL_REMOVE_")))
                back(markup, lang, edit == null ? here : edit, true);
        }
        return path;
    }

    record Reply(List<String> path, String query) {}

    Reply reply(long user, String command, String input, BotState before, BotState after, InlineKeyboardMarkup markup, Lang lang) {
        if (command != null) {
            var path = command.equals("MORE_SEARCH") ? List.of("NAV:list", command) : advance(List.of(), command);
            return new Reply(path, null);
        }
        Key key = prompts.getIfPresent(user);
        Screen prompt = key == null ? null : screens.getIfPresent(key);
        var path = prompt == null ? List.<String>of() : prompt.path;
        String query = prompt == null ? null : prompt.search;
        if (before == BotState.WAITING_FOR_SEARCH) {
            if (after == BotState.IDLE) {
                back(markup, lang, current(path), true);
                path = advance(path, "SEARCH_PAGE_0");
                query = input.strip();
            } else back(markup, lang, parent(path), true);
        } else if (before == BotState.WAITING_FOR_BULK_ADD || before == BotState.WAITING_FOR_ICS_FILE) {
            back(markup, lang, current(path), true);
        } else if (before == BotState.WAITING_FOR_EVENT) {
            boolean updated = after == BotState.IDLE && current(path) != null && current(path).startsWith("H:view:");
            back(markup, lang, updated ? parent(path) : current(path), false);
        } else if (before == BotState.WAITING_FOR_EDIT_NAME || before == BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP
                || before == BotState.WAITING_FOR_EDIT_DATE) {
            if (after == BotState.IDLE || before == BotState.WAITING_FOR_EDIT_DATE)
                back(markup, lang, editMenu(path), after == BotState.IDLE);
        } else if (before == BotState.WAITING_FOR_NOTE || before == BotState.WAITING_FOR_USERNAME) {
            if (after == BotState.IDLE) {
                while (!path.isEmpty() && !current(path).startsWith("FC:open:")) path = path.subList(0, path.size() - 1);
                back(markup, lang, parent(path), false);
            }
        }
        return new Reply(path, query);
    }

    void remember(long user, int message, Reply reply, InlineKeyboardMarkup markup, BotState state) {
        var key = new Key(user, message);
        boolean prompt = state != null && state != BotState.IDLE;
        if (!prompt) prompts.invalidate(user);
        if (markup == null && (!prompt || state == BotState.WAITING_FOR_ICS_CONFIRM
                || state == BotState.WAITING_FOR_QUICK_CONFIRM)) {
            screens.invalidate(key);
            return;
        }
        var buttons = new HashSet<String>();
        if (markup != null) for (var row : markup.getKeyboard()) for (var button : row)
            if (button.getCallbackData() != null) buttons.add(button.getCallbackData());
        // Only the current prompt may clear a saved note or username.
        boolean exclusive = prompt || buttons.stream().anyMatch(b -> b.startsWith("FC:erase:") || b.startsWith("FC:unlink:"));
        screens.put(key, new Screen(reply.path, buttons, reply.query, exclusive));
        if (exclusive && (markup != null || prompts.getIfPresent(user) == null)) prompts.put(user, key);
    }
}
