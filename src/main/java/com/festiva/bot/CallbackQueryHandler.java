package com.festiva.bot;

import com.festiva.command.Navigation;
import com.festiva.command.handler.CityPicker;
import com.festiva.holiday.UpcomingEventsHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.command.handler.BirthdayFilterHandler;
import com.festiva.command.handler.BirthdayPeriodListService;
import com.festiva.command.handler.BirthdayView;
import com.festiva.command.handler.BulkAddCommandHandler;
import com.festiva.command.handler.ImportIcsCommandHandler;
import com.festiva.command.handler.JubileeCommandHandler;
import com.festiva.command.handler.SearchCommandHandler;
import com.festiva.command.handler.SettingsCommandHandler;
import com.festiva.command.handler.StatsCommandHandler;
import com.festiva.command.handler.TodayCommandHandler;
import com.festiva.command.handler.UpcomingBirthdaysCommandHandler;
import com.festiva.friend.api.FriendAction;
import com.festiva.friend.api.FriendCallbackService;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.AddFriendCommandHandler;
import com.festiva.friend.handler.FriendCardHandler;
import com.festiva.holiday.HolidayHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.importing.PendingIcsImportService;
import com.festiva.notification.SnoozeHandler;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.AccountDeletionAction;
import com.festiva.user.api.AccountDeletionService;
import com.festiva.user.api.UserLanguageCallbackService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.util.List;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class CallbackQueryHandler {

    public static final String ACTION_ABOUT = "ACTION_ABOUT";

    private final UpcomingEventsHandler events;
    private final HolidayHandler holidays;
    private final FriendCardHandler cards;
    private final AddFriendCommandHandler add;
    private final SnoozeHandler snoozes;
    private final BirthdayFilterHandler birthdayFilters;
    private final StatsCommandHandler statsHandler;
    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UpcomingBirthdaysCommandHandler upcomingHandler;
    private final SearchCommandHandler searchHandler;
    private final TodayCommandHandler todayHandler;
    private final JubileeCommandHandler jubileeHandler;
    private final BirthdayPeriodListService birthdayPeriodListService;
    private final BulkAddCommandHandler bulkAddHandler;
    private final FriendCallbackService friendCallbackService;
    private final MoreCallbackHandler moreCallbackHandler;
    private final AccountDeletionService accountDeletionService;
    private final UserLanguageCallbackService userLanguageCallbackService;
    private final UserPreferenceService userPreferenceService;
    private final PendingIcsImportService pendingIcsImportService;

    public EditMessageText handle(CallbackQuery callbackQuery) {
        return handle(callbackQuery, null);
    }

    EditMessageText handle(CallbackQuery callbackQuery, String search) {
        if (callbackQuery == null) {
            return null;
        }

        String data = callbackQuery.getData();
        MaybeInaccessibleMessage message = callbackQuery.getMessage();
        if (data == null || message == null) {
            return null;
        }

        long chatId = message.getChatId();
        int messageId = message.getMessageId();
        long userId = callbackQuery.getFrom().getId();
        Lang lang = languageOf(userId);

        if (userStateService.getState(userId) == BotState.WAITING_FOR_SEARCH
                && (data.startsWith("BV:LIST:") || data.startsWith("LIST_"))) userStateService.clearState(userId);
        CallbackResult result = dispatch(data, chatId, userId, lang, search);
        if (result == null) {
            return null;
        }
        if (result.sendMessage != null) {
            return toEdit(result.sendMessage, messageId);
        }

        EditMessageText.EditMessageTextBuilder<?, ?> builder = EditMessageText.builder()
                .chatId(chatId)
                .messageId(messageId)
                .parseMode("HTML")
                .text(result.text != null ? result.text : "");
        if (result.markup != null) {
            builder.replyMarkup(result.markup);
        }
        return builder.build();
    }

    private CallbackResult dispatch(String data, long chatId, long userId, Lang lang, String search) {
        if (data.startsWith(AccountDeletionAction.CONFIRM_DELETE) || data.startsWith(AccountDeletionAction.CANCEL_DELETE)) {
            return chatId == userId ? handleAccountDecision(data, userId, lang) : null;
        }
        if (data.startsWith(ImportIcsCommandHandler.CALLBACK_ICS_CONFIRM)
                || data.startsWith(ImportIcsCommandHandler.CALLBACK_ICS_CANCEL)) {
            return chatId == userId ? handleImportDecision(data, userId, lang) : null;
        }
        if (data.startsWith("UP:")) {
            if (chatId != userId) return null;
            if (UpcomingEventsHandler.isPage(data)) userStateService.clearState(userId);
            return events.browse(data, userId, lang);
        }
        if (data.startsWith("H:")) return chatId == userId ? holidays.handle(data, userId, lang) : null;
        CallbackResult r;
        if (data.startsWith("FD:" + BirthdayView.PREFIX)) return birthdayFilters.browse(data, userId, lang);
        if (data.startsWith("FD:" + SearchCommandHandler.SEARCH_PAGE_PREFIX))
            return handleSearchPage(data.substring(3), userId, lang, true, search);
        if (data.startsWith(SearchCommandHandler.SEARCH_PAGE_PREFIX))
            return handleSearchPage(data, userId, lang, false, search);
        if (data.startsWith("FC:")) return cards.handle(data, userId, lang);
        if (data.startsWith("QA:")) return add.confirm(data, userId, lang);
        if (data.startsWith("SZ:")) return snoozes.handle(data, userId, lang);
        if (BirthdayView.IGNORE.equals(data)) return null; // Already acknowledged by BirthdayBot.
        if (data.startsWith(BirthdayView.PREFIX)) return birthdayFilters.browse(data, userId, lang);
        if (data.startsWith(StatsCommandHandler.PREFIX)) return statsHandler.details(data, userId, lang);
        if ((r = friendCallbackService.handle(data, userId, lang)) != null) {
            return r;
        }
        if ((r = dispatchMisc(data, chatId, userId, lang)) != null) {
            return r;
        }

        log.atWarn()
                .setMessage("callback_unknown")
                .log();
        return null;
    }

    private CallbackResult dispatchMisc(String data, long chatId, long userId, Lang lang) {
        CallbackResult r;
        if (data.startsWith(TodayCommandHandler.TODAY_PAGE_PREFIX)) {
            return handleTodayPage(data, userId, lang);
        }
        if (data.startsWith(JubileeCommandHandler.JUBILEE_PAGE_PREFIX)) {
            return handleJubileePage(data, userId, lang);
        }
        if (data.startsWith(BirthdayPeriodListService.CALLBACK_PREFIX)) {
            userStateService.clearState(userId);
        }
        if ((r = birthdayPeriodListService.handleCallback(data, userId, lang)) != null) {
            return r;
        }
        if (data.startsWith(SettingsCommandHandler.SETTINGS_HOUR_PREFIX)) {
            return handleSettingsHour(data, userId, lang);
        }
        if (data.startsWith(SettingsCommandHandler.SETTINGS_TZ_REGION_PREFIX)) {
            return handleSettingsTzRegion(data, userId, lang);
        }
        if (data.startsWith(SettingsCommandHandler.SETTINGS_TZ_PREFIX)) {
            return handleSettingsTz(data, userId, lang);
        }
        if (data.startsWith(UpcomingBirthdaysCommandHandler.UPCOMING_DAYS_PREFIX)) {
            userStateService.clearState(userId);
            return handleUpcoming(data, userId, lang);
        }
        if (data.startsWith(UpcomingBirthdaysCommandHandler.UPCOMING_PAGE_PREFIX)) {
            return handleUpcomingPage(data, userId, lang);
        }
        if ((r = moreCallbackHandler.handle(data, chatId, userId, lang)) != null) {
            return r;
        }
        if ((r = userLanguageCallbackService.handle(data, userId)) != null) {
            return r;
        }

        switch (data) {
            case "NAV:birthday" -> {
                var prompt = handleActionAdd(userId, lang);
                return new CallbackResult(prompt.text, Navigation.backMarkup(lang, "NAV:add"));
            }
            case "NAV:hour" -> {
                return new CallbackResult(Messages.get(lang, "hour_prompt"),
                        SettingsCommandHandler.hours(notifyHourOf(userId), lang));
            }
            case "NAV:zone" -> {
                userStateService.clearState(userId);
                return new CallbackResult(Messages.get(lang, "zone_region"), CityPicker.regions(lang));
            }
            case "NAV:city" -> {
                userStateService.clearState(userId);
                userStateService.setState(userId, BotState.WAITING_FOR_CITY);
                return new CallbackResult(Messages.get(lang, "zone_prompt"), Navigation.backMarkup(lang, "NAV:zone"));
            }
            case FriendAction.ACTION_ADD -> {
                return handleActionAdd(userId, lang);
            }
            case ACTION_ABOUT -> {
                return new CallbackResult(Messages.get(lang, Messages.ABOUT), null);
            }
            case BulkAddCommandHandler.CALLBACK_PASTE -> {
                return new CallbackResult(bulkAddHandler.promptPaste(chatId, userId, lang));
            }
            case BulkAddCommandHandler.CALLBACK_CSV -> {
                bulkAddHandler.sendCsvTemplate(chatId, lang);
                return new CallbackResult(bulkAddHandler.promptPaste(chatId, userId, lang));
            }
            case BulkAddCommandHandler.CALLBACK_ICS -> {
                userStateService.setState(userId, BotState.WAITING_FOR_ICS_FILE);
                return new CallbackResult(Messages.get(lang, Messages.ICS_PROMPT), Navigation.backMarkup(lang, "NAV:add"));
            }
            default -> {
                return null;
            }
        }
    }

    // ── Settings ─────────────────────────────────────────────────────────────

    private CallbackResult handleSettingsHour(String data, long userId, Lang lang) {
        try {
            int hour = Integer.parseInt(data.substring(SettingsCommandHandler.SETTINGS_HOUR_PREFIX.length()));
            if (hour < 0 || hour > 23) {
                log.atDebug()
                        .setMessage("callback_settings_hour_invalid")
                        .addKeyValue("hour", hour)
                        .log();
                return sessionExpired(lang);
            }
            userPreferenceService.setNotifyHour(userId, hour);
            return new CallbackResult(Messages.get(lang, Messages.SETTINGS_HOUR_SET, hour),
                    SettingsCommandHandler.menu(lang));
        } catch (NumberFormatException e) {
            log.atDebug()
                    .setMessage("callback_settings_hour_parse_failed")
                    .log();
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleSettingsTzRegion(String data, long userId, Lang lang) {
        String region = data.substring(SettingsCommandHandler.SETTINGS_TZ_REGION_PREFIX.length());
        return CityPicker.region(region, timezoneOf(userId), lang);
    }

    private CallbackResult handleSettingsTz(String data, long userId, Lang lang) {
        String tz = data.substring(SettingsCommandHandler.SETTINGS_TZ_PREFIX.length());
        String confirmation = CityPicker.confirmation(tz, lang, notifyHourOf(userId));
        if (confirmation == null) return sessionExpired(lang);
        userStateService.clearState(userId);
        userPreferenceService.setTimezone(userId, tz);
        return new CallbackResult(confirmation, SettingsCommandHandler.menu(lang));
    }

    // ── Upcoming ─────────────────────────────────────────────────────────────

    private CallbackResult handleUpcoming(String data, long userId, Lang lang) {
        try {
            int days = Integer.parseInt(data.substring(UpcomingBirthdaysCommandHandler.UPCOMING_DAYS_PREFIX.length()));
            if (!Set.of(7, 14, 30).contains(days)) {
                log.atDebug()
                        .setMessage("callback_upcoming_days_invalid")
                        .addKeyValue("days", days)
                        .log();
                return sessionExpired(lang);
            }

            UpcomingBirthdaysCommandHandler.View view = upcomingHandler.view(userId, lang, days, 0);
            return new CallbackResult(view.text(), view.markup());
        } catch (NumberFormatException e) {
            log.atDebug()
                    .setMessage("callback_upcoming_days_parse_failed")
                    .log();
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleUpcomingPage(String data, long userId, Lang lang) {
        try {
            String payload = data.substring(UpcomingBirthdaysCommandHandler.UPCOMING_PAGE_PREFIX.length());
            String[] parts = payload.split("_");
            if (parts.length != 2) {
                return sessionExpired(lang);
            }
            int days = Integer.parseInt(parts[0]);
            int page = Integer.parseInt(parts[1]);
            if (!Set.of(7, 14, 30).contains(days) || page < 0) {
                return sessionExpired(lang);
            }
            UpcomingBirthdaysCommandHandler.View view = upcomingHandler.view(userId, lang, days, page);
            return new CallbackResult(view.text(), view.markup());
        } catch (NumberFormatException e) {
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleSearchPage(String data, long userId, Lang lang, boolean detailed, String search) {
        try {
            int page = Integer.parseInt(data.substring(SearchCommandHandler.SEARCH_PAGE_PREFIX.length()));
            String query = search == null ? userStateService.getLastSearchQuery(userId) : search;
            if (page < 0 || query == null || query.isBlank()) {
                return sessionExpired(lang);
            }
            SearchCommandHandler.View view = detailed ? searchHandler.view(userId, lang, query, page, true)
                    : searchHandler.view(userId, lang, query, page);
            return view == null ? sessionExpired(lang) : new CallbackResult(view.text(), view.markup());
        } catch (NumberFormatException e) {
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleTodayPage(String data, long userId, Lang lang) {
        try {
            int page = Integer.parseInt(data.substring(TodayCommandHandler.TODAY_PAGE_PREFIX.length()));
            if (page < 0) {
                return sessionExpired(lang);
            }
            TodayCommandHandler.View view = todayHandler.view(userId, lang, page);
            return new CallbackResult(view.text(), view.markup());
        } catch (NumberFormatException e) {
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleJubileePage(String data, long userId, Lang lang) {
        try {
            int page = Integer.parseInt(data.substring(JubileeCommandHandler.JUBILEE_PAGE_PREFIX.length()));
            if (page < 0) {
                return sessionExpired(lang);
            }
            JubileeCommandHandler.View view = jubileeHandler.view(userId, lang, page);
            return new CallbackResult(view.text(), view.markup());
        } catch (NumberFormatException e) {
            return sessionExpired(lang);
        }
    }

    // ── Add / Language ────────────────────────────────────────────────────────

    private CallbackResult handleActionAdd(long userId, Lang lang) {
        userStateService.clearState(userId);
        userStateService.setState(userId, com.festiva.state.BotState.WAITING_FOR_ADD_FRIEND_NAME);
        return new CallbackResult(Messages.get(lang, Messages.ENTER_NAME), Navigation.backMarkup(lang, "NAV:add"));
    }

    private CallbackResult handleAccountDecision(String data, long userId, Lang lang) {
        boolean confirm = data.startsWith(AccountDeletionAction.CONFIRM_DELETE + ":");
        if (!confirm && !data.startsWith(AccountDeletionAction.CANCEL_DELETE + ":")) return sessionExpired(lang);
        String token = data.substring(data.indexOf(':') + 1);
        if (!userStateService.consumeRemoval(userId, AccountDeletionAction.CONFIRM_DELETE, token)) return sessionExpired(lang);
        if (!confirm) {
            return new CallbackResult(Messages.get(lang, Messages.DELETE_ACCOUNT_CANCEL), MessageBuilder.settingsButtonMarkup(lang));
        }
        accountDeletionService.deleteAccount(userId);
        return new CallbackResult(Messages.get(lang, Messages.DELETE_ACCOUNT_DONE), null);
    }

    private CallbackResult handleImportDecision(String data, long userId, Lang lang) {
        if (userStateService.getState(userId) != BotState.WAITING_FOR_ICS_CONFIRM) return sessionExpired(lang);
        var preview = pendingIcsImportService.get(userId);
        if (preview == null || preview.getId() == null || preview.getFriends() == null || preview.getFriends().isEmpty()) {
            userStateService.clearState(userId);
            return sessionExpired(lang);
        }
        // Old buttons must neither save nor clear a newer preview.
        if (data.equals(ImportIcsCommandHandler.CALLBACK_ICS_CANCEL + ":" + preview.getId())) {
            userStateService.clearState(userId);
            return new CallbackResult(Messages.get(lang, Messages.ICS_CANCELLED), null);
        }
        if (!data.equals(ImportIcsCommandHandler.CALLBACK_ICS_CONFIRM + ":" + preview.getId())) return sessionExpired(lang);
        List<Friend> pending = preview.getFriends();
        List<Friend> currentFriends = friendService.getFriends(userId);
        Set<String> existingNames = currentFriends.stream()
                .map(friend -> Friend.normalizeName(friend.getName()))
                .collect(java.util.stream.Collectors.toSet());

        int currentCount = currentFriends.size();
        int saved = 0;
        int duplicateCount = 0;
        int rejectedCount = 0;
        int failureCount = 0;

        for (Friend friend : pending) {
            String normalizedName = Friend.normalizeName(friend.getName());
            if (normalizedName.isBlank() || existingNames.contains(normalizedName)) {
                duplicateCount++;
                continue;
            }

            if (currentCount + saved >= FriendService.FRIEND_CAP) {
                break;
            }

            try {
                friendService.addFriend(userId, friend);
                existingNames.add(normalizedName);
                saved++;
            } catch (IllegalArgumentException e) {
                rejectedCount++;
            } catch (Exception e) {
                failureCount++;
                log.atWarn()
                        .setMessage("ics_import_save_failed")
                        .log();
            }
        }

        userStateService.clearState(userId);

        log.atInfo()
                .setMessage("ics_import_completed")
                .addKeyValue("pendingCount", pending.size())
                .addKeyValue("savedCount", saved)
                .addKeyValue("duplicateCount", duplicateCount)
                .addKeyValue("rejectedCount", rejectedCount)
                .addKeyValue("failureCount", failureCount)
                .addKeyValue("capReached", currentCount + saved >= FriendService.FRIEND_CAP)
                .log();

        String message = saved > 0
                ? Messages.get(lang, Messages.ICS_DONE, saved)
                : Messages.get(lang, Messages.ICS_NONE_SAVED);
        return new CallbackResult(message, saved > 0 ? MessageBuilder.coffeeMarkup(lang) : null);
    }

    private EditMessageText toEdit(SendMessage msg, int messageId) {
        EditMessageText.EditMessageTextBuilder<?, ?> builder = EditMessageText.builder()
                .chatId(msg.getChatId())
                .messageId(messageId)
                .parseMode("HTML")
                .text(msg.getText());

        if (msg.getReplyMarkup() instanceof InlineKeyboardMarkup inlineKeyboardMarkup) {
            builder.replyMarkup(inlineKeyboardMarkup);
        }

        return builder.build();
    }

    private CallbackResult sessionExpired(Lang lang) {
        return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
    }

    private Lang languageOf(long userId) {
        return userPreferenceService.getLanguage(userId);
    }

    private int notifyHourOf(long userId) {
        return userPreferenceService.getNotifyHour(userId);
    }

    private String timezoneOf(long userId) {
        return userPreferenceService.getTimezone(userId);
    }
}
