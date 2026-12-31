package com.festiva.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.festiva.abuse.BotAbuseGuard;
import com.festiva.command.CommandRouter;
import com.festiva.command.Navigation;
import com.festiva.command.handler.BirthdayView;
import com.festiva.state.BotState;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.metrics.MetricsSender;
import com.festiva.metrics.TelegramPollingMetrics;
import com.festiva.notification.NotificationSender;
import com.festiva.state.UserStateService;
import com.festiva.user.api.AccountDeletionAction;
import com.festiva.user.api.UserPreferenceService;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.longpolling.util.ExponentialBackOff;
import org.telegram.telegrambots.longpolling.util.TelegramOkHttpClientFactory;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;


@Slf4j
@Component
@SuppressWarnings("unused")
public class BirthdayBot implements LongPollingUpdateConsumer, NotificationSender {

    private final String botToken;
    @Value("${telegram.bot.polling-enabled:true}")
    private boolean pollingEnabled = true;
    private final TelegramClient telegramClient;
    private TelegramBotsLongPollingApplication botsApplication;
    private final MenuHistory history = new MenuHistory();
    private final UserStateService sessions;
    private final CommandRouter commandRouter;
    private final CallbackQueryHandler callbackQueryHandler;
    private final MetricsSender metricsSender;
    private final BotCommandsService commandsService;
    private final UserPreferenceService userPreferenceService;
    private final BotAbuseGuard abuseGuard;
    private final ObservationRegistry observationRegistry;
    private final TelegramPollingMetrics pollingMetrics;
    private final ThreadPoolExecutor updates = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), Thread.ofPlatform().name("festiva-updates-", 0).factory());

    public BirthdayBot(CommandRouter commandRouter,
                       CallbackQueryHandler callbackQueryHandler,
                       TelegramClient telegramClient,
                       @Value("${telegram.bot.token}") String botToken,
                       MetricsSender metricsSender,
                       BotCommandsService commandsService,
                       UserStateService userStateService,
                       UserPreferenceService userPreferenceService,
                       BotAbuseGuard abuseGuard,
                       ObservationRegistry observationRegistry,
                       TelegramPollingMetrics pollingMetrics) {
        this.sessions = userStateService;
        this.botToken = botToken;
        this.telegramClient = telegramClient;
        this.commandRouter = commandRouter;
        this.callbackQueryHandler = callbackQueryHandler;
        this.metricsSender = metricsSender;
        this.commandsService = commandsService;
        this.userPreferenceService = userPreferenceService;
        this.abuseGuard = abuseGuard;
        this.observationRegistry = observationRegistry;
        this.pollingMetrics = pollingMetrics;
    }

    @PostConstruct
    public void start() {
        if (!pollingEnabled) {
            log.info("telegram_bot_polling_disabled");
            return;
        }
        try {
            userPreferenceService.restoreTelegramBlocks();
            botsApplication = new TelegramBotsLongPollingApplication(ObjectMapper::new,
                    new TelegramOkHttpClientFactory.DefaultOkHttpClientCreator(),
                    Executors::newSingleThreadScheduledExecutor,
                    () -> pollingMetrics.observe(new ExponentialBackOff()));
            botsApplication.registerBot(botToken, this);
            log.atInfo()
                    .setMessage("telegram_bot_started")
                    .log();
        } catch (TelegramApiException e) {
            log.atError()
                    .setMessage("telegram_bot_start_failed")
                    .log();
            throw new IllegalStateException("bot.start.failed");
        }
        commandsService.registerGlobalCommands();
    }

    @Override
    public void consume(List<Update> batch) {
        for (Update update : batch) {
            if (!admit(update)) continue;
            try { updates.execute(() -> handleAdmitted(update)); }
            catch (RejectedExecutionException ignored) { abuseGuard.queueFull(); }
        }
    }

    public void consume(Update update) {
        if (admit(update)) handleAdmitted(update);
    }

    private boolean admit(Update update) {
        return update != null && abuseGuard.allowUpdate(extractUserId(update));
    }

    private void handleAdmitted(Update update) {
        if (update.getMyChatMember() != null) {
            var change = update.getMyChatMember();
            if (change.getChat() == null || !"private".equals(change.getChat().getType())
                    || change.getFrom() == null || !change.getFrom().getId().equals(change.getChat().getId())
                    || change.getDate() == null || change.getNewChatMember() == null) return;
            String status = change.getNewChatMember().getStatus();
            if ("kicked".equals(status) || "member".equals(status))
                recordAccess(change.getChat().getId(), change.getDate(), "kicked".equals(status));
            return;
        }
        if (update.hasCallbackQuery()) {
            var callback = update.getCallbackQuery();
            long user = extractUserId(update);
            boolean expired = callback.getMessage() != null && callback.getData() != null && user == extractChatId(update)
                    && history.stale(user, callback.getMessage().getMessageId(), callback.getData());
            try {
                var answer = AnswerCallbackQuery.builder().callbackQueryId(callback.getId());
                if (expired) answer.text(Messages.get(userPreferenceService.getLanguage(user), Messages.SESSION_EXPIRED));
                telegramClient.execute(answer.build());
            } catch (TelegramApiException | RuntimeException e) {
                log.atWarn()
                        .setMessage("telegram_callback_ack_failed")
                        .log();
            }
            if (expired) return;
        }

        String type = update.hasCallbackQuery() ? "callback" : update.hasMessage() ? "message" : "other";
        Observation.createNotStarted("festiva.telegram.update", observationRegistry)
                .lowCardinalityKeyValue("update.type", type)
                .observe(() -> processUpdate(update, type));
    }

    private void recordAccess(long user, long at, boolean blocked) {
        try {
            userPreferenceService.telegramAccess(user, at, blocked);
        } catch (RuntimeException unavailable) {
            log.error("telegram_access_update_failed");
        }
    }

    private void processUpdate(Update update, String updateType) {
        long startTime = System.nanoTime();
        long userId = extractUserId(update);
        long chatId = extractChatId(update);
        String status = "SUCCESS";
        try {
            routeUpdate(update, userId, chatId);
        } catch (TelegramApiException | RuntimeException failure) {
            status = "ERROR";
            Observation current = observationRegistry.getCurrentObservation();
            if (current != null) current.error(new IllegalStateException("UPDATE_FAILED"));
            log.atError()
                    .setMessage("telegram_update_processing_failed")
                    .addKeyValue("updateType", updateType)
                    .log();

            try {
                if (chatId > 0 && userId > 0) {
                    Lang lang = userPreferenceService.getLanguage(userId);
                    String errorMsg = lang == Lang.RU
                            ? "⚠️ Произошла ошибка. Попробуйте снова или используйте /cancel"
                            : "⚠️ An error occurred. Please try again or use /cancel";
                    telegramClient.execute(SendMessage.builder().chatId(chatId).text(errorMsg).build());
                }
            } catch (Exception fallbackError) {
                log.atError()
                        .setMessage("telegram_update_fallback_message_failed")
                        .log();
            }
        }
        // Telemetry must never turn a completed command into a second, misleading reply.
        try {
            metricsSender.sendMetrics(update, status, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime));
        } catch (RuntimeException unavailable) {
            log.warn("telegram_update_metrics_failed");
        }
    }

    private void routeUpdate(Update update, long userId, long chatId) throws TelegramApiException {
        if (chatId != 0 && userId != 0 && chatId != userId) {
            Lang lang = userPreferenceService.getLanguage(userId);
            telegramClient.execute(SendMessage.builder()
                    .chatId(chatId)
                    .text(Messages.get(lang, Messages.PRIVATE_CHAT_ONLY))
                    .build());
            return;
        }
        if (chatId > 0 && userId > 0) {
            long at = update.hasCallbackQuery() ? java.time.Instant.now().getEpochSecond()
                    : update.getMessage().getDate() == null ? 0 : update.getMessage().getDate();
            commandsService.ensureCommandsForUser(chatId, userPreferenceService.privateInteraction(userId, at));
        }
        if (update.hasCallbackQuery()) handleCallback(update, userId);
        else if (update.hasMessage()) handleMessage(update, userId, chatId);
    }

    private void handleCallback(Update update, long userId) throws TelegramApiException {
        var callback = update.getCallbackQuery();
        if (callback.getMessage() == null || callback.getData() == null) return;
        int message = callback.getMessage().getMessageId();
        String action = callback.getData();
        // A different message must never inherit an outstanding note, date or name input.
        if (!BirthdayView.IGNORE.equals(action) && history.differentPrompt(userId, message)
                && sessions.getState(userId) != BotState.IDLE) {
            sessions.clearState(userId);
        }
        // Drop private queries before a confirmed removal, even if a database or reply step fails.
        if (action.startsWith(AccountDeletionAction.CONFIRM_DELETE + ":")) history.forget(userId);
        String search = history.search(userId, message);
        EditMessageText edit = callbackQueryHandler.handle(callback, search);
        if (edit == null) return;
        var path = history.callback(userId, message, action, edit.getReplyMarkup(), userPreferenceService.getLanguage(userId));
        try {
            telegramClient.execute(edit);
            history.remember(userId, message, new MenuHistory.Reply(path, search), edit.getReplyMarkup(), sessions.getState(userId));
        } catch (TelegramApiException e) {
            if (e.getMessage() == null || !e.getMessage().contains("message is not modified")) {
                throw e;
            }
        }
    }

    private void handleMessage(Update update, long userId, long chatId) throws TelegramApiException {
        var before = sessions.getState(userId);
        SendMessage response = commandRouter.route(update);
        if (response == null) return;
        String text = update.getMessage().getText();
        var after = sessions.getState(userId);
        Lang language = userPreferenceService.getLanguage(userId);
        if (response.getReplyMarkup() == null && (before == BotState.WAITING_FOR_BULK_ADD
                || before == BotState.WAITING_FOR_EVENT || before == BotState.WAITING_FOR_ICS_FILE))
            response.setReplyMarkup(Navigation.backMarkup(language, "NAV:add"));
        var markup = response.getReplyMarkup() instanceof InlineKeyboardMarkup inline ? inline : null;
        var reply = history.reply(userId, Navigation.entry(text), text, before, after,
                markup, language);
        var sent = telegramClient.execute(response);
        if (sent != null && sent.getMessageId() != null)
            history.remember(userId, sent.getMessageId(), reply, markup, after);
        if (userId > 0 && chatId == userId && text != null && text.matches("/start(?:@\\w+)?(?:\\s.*)?")) {
            Integer sentAt = update.getMessage().getDate();
            offerHolidaySetup(userId, sentAt == null ? 0 : sentAt);
        }
    }

    private void offerHolidaySetup(long user, long startedAt) {
        try {
            String setup = userPreferenceService.beginHolidaySetup(user, startedAt);
            if (setup == null) return;
            var screen = com.festiva.holiday.HolidaySetup.first(setup, userPreferenceService.getLanguage(user));
            telegramClient.execute(com.festiva.command.MessageBuilder.html(user, screen.text, screen.markup));
        } catch (TelegramApiException | RuntimeException failure) {
            log.warn("holiday_setup_unavailable");
        }
    }

    @PreDestroy
    public void stop() throws Exception {
        try {
            if (botsApplication != null) botsApplication.close();
        } finally {
            updates.shutdown();
            if (!updates.awaitTermination(20, TimeUnit.SECONDS)) updates.shutdownNow();
        }
    }

    public boolean send(long telegramUserId, String text) {
        return send(telegramUserId, text, null);
    }

    @Override
    public boolean send(long telegramUserId, String text,
                        InlineKeyboardMarkup markup) {
        try {
            var accepted = telegramClient.execute(SendMessage.builder().chatId(telegramUserId).parseMode("HTML").text(text).replyMarkup(markup).build());
            return accepted != null && accepted.getMessageId() != null && accepted.getMessageId() > 0;
        } catch (TelegramApiException | RuntimeException e) {
            if (e instanceof TelegramApiRequestException requestFailure
                    && Integer.valueOf(403).equals(requestFailure.getErrorCode())
                    && "Forbidden: bot was blocked by the user".equalsIgnoreCase(requestFailure.getApiResponse())) {
                throw new RecipientUnavailableException();
            }
            if (e instanceof TelegramApiRequestException rejected && rejected.getErrorCode() != null
                    && rejected.getErrorCode() >= 400 && rejected.getErrorCode() < 500) {
                throw new RejectedException();
            }
            log.error("telegram_notification_send_uncertain");
            return false;
        }
    }

    private long extractChatId(Update update) {
        if (update.hasCallbackQuery() && update.getCallbackQuery().getMessage() != null) {
            return update.getCallbackQuery().getMessage().getChatId();
        }
        if (update.hasMessage()) {
            return update.getMessage().getChatId();
        }
        return 0;
    }

    private long extractUserId(Update update) {
        if (update.getMyChatMember() != null && update.getMyChatMember().getFrom() != null)
            return update.getMyChatMember().getFrom().getId();
        if (update.hasCallbackQuery() && update.getCallbackQuery().getFrom() != null) {
            return update.getCallbackQuery().getFrom().getId();
        }
        if (update.hasMessage() && update.getMessage().getFrom() != null) {
            return update.getMessage().getFrom().getId();
        }
        return 0;
    }
}
