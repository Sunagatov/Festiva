package com.festiva.bot;

import com.festiva.command.CommandRouter;
import com.festiva.abuse.BotAbuseGuard;
import com.festiva.i18n.Lang;
import com.festiva.metrics.MetricsSender;
import com.festiva.notification.NotificationSender.RecipientUnavailableException;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.reset;

class BirthdayBotPollingTest extends com.festiva.i18n.MessagesTestSupport {
    @Test
    void providerAcceptanceRequiresAValidMessageAndUncertainFailureReturnsFalse() throws Exception {
        var client = mock(TelegramClient.class);
        var bot = new BirthdayBot(null,null,client,"unused",null,null,null,null,
                new BotAbuseGuard(30,300,3,20),io.micrometer.observation.ObservationRegistry.NOOP,pollingMetrics());
        var message = mock(Message.class);
        when(message.getMessageId()).thenReturn(123);
        when(client.execute(org.mockito.ArgumentMatchers.any(SendMessage.class))).thenReturn(message)
                .thenReturn(null).thenThrow(new org.telegram.telegrambots.meta.exceptions.TelegramApiException("private transport details"));
        org.assertj.core.api.Assertions.assertThat(bot.send(42L,"private body")).isTrue();
        org.assertj.core.api.Assertions.assertThat(bot.send(42L,"private body")).isFalse();
        org.assertj.core.api.Assertions.assertThat(bot.send(42L,"private body")).isFalse();
    }

    @Test
    void onlyPrivateMembershipChangesUpdateTheOwnersAvailability() {
        var prefs = mock(UserPreferenceService.class);
        var client = mock(TelegramClient.class);
        var bot = new BirthdayBot(null, null, client, "unused", null, null, null, prefs,
                new BotAbuseGuard(30, 300, 3, 20), io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        var change = mock(org.telegram.telegrambots.meta.api.objects.chatmember.ChatMemberUpdated.class);
        var member = mock(org.telegram.telegrambots.meta.api.objects.chatmember.ChatMember.class);
        when(change.getChat()).thenReturn(new org.telegram.telegrambots.meta.api.objects.chat.Chat(42L, "private"));
        when(change.getFrom()).thenReturn(new User(42L, "Fixture", false));
        when(change.getDate()).thenReturn(100);
        when(change.getNewChatMember()).thenReturn(member);
        when(member.getStatus()).thenReturn("kicked", "member");
        var update = new Update();
        update.setMyChatMember(change);
        bot.consume(update);
        when(change.getDate()).thenReturn(200);
        bot.consume(update);
        verify(prefs).telegramAccess(42L, 100, true);
        verify(prefs).telegramAccess(42L, 200, false);
        reset(prefs);
        when(change.getChat()).thenReturn(new org.telegram.telegrambots.meta.api.objects.chat.Chat(-42L, "group"));
        bot.consume(update);
        verifyNoInteractions(prefs, client);
    }

    @Test
    void explicitlyBlockedRecipientIsUnavailableButOtherForbiddenErrorsStillFail() throws Exception {
        var client = mock(TelegramClient.class);
        var bot = new BirthdayBot(null, null, client, "unused", null,
                null, null, null, new BotAbuseGuard(30, 300, 3, 20),
                io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        var response = new ApiResponse<>(false, 403, "Forbidden: bot was blocked by the user", null, null);
        when(client.execute(org.mockito.ArgumentMatchers.any(SendMessage.class)))
                .thenThrow(new TelegramApiRequestException("send failed", response))
                .thenThrow(new TelegramApiRequestException("send failed",
                        new ApiResponse<>(false, 403, "Forbidden: bot is not a member", null, null)));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bot.send(42L, "Reminder"))
                .isInstanceOf(RecipientUnavailableException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bot.send(42L, "Reminder"))
                .isInstanceOf(com.festiva.notification.NotificationSender.RejectedException.class);
    }

    @Test
    void telegramProcessingCreatesAnObservationAndMarksCaughtFailures() throws Exception {
        var registry = io.micrometer.observation.ObservationRegistry.create();
        var stopped = new java.util.concurrent.atomic.AtomicReference<io.micrometer.observation.Observation.Context>();
        registry.observationConfig().observationHandler(new io.micrometer.observation.ObservationHandler<>() {
            public boolean supportsContext(io.micrometer.observation.Observation.Context context) { return true; }
            public void onStop(io.micrometer.observation.Observation.Context context) { stopped.set(context); }
        });
        var router = mock(CommandRouter.class);
        when(router.route(org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("test failure"));
        var preferences = mock(UserPreferenceService.class);
        when(preferences.getLanguage(42L)).thenReturn(Lang.EN);
        var bot = new BirthdayBot(router, mock(CallbackQueryHandler.class), mock(TelegramClient.class), "unused",
                mock(MetricsSender.class), mock(BotCommandsService.class), mock(com.festiva.state.UserStateService.class), preferences,
                new BotAbuseGuard(30, 300, 3, 20), registry, pollingMetrics());
        User user = mock(User.class);
        when(user.getId()).thenReturn(42L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(42L);
        Update update = mock(Update.class);
        when(update.hasMessage()).thenReturn(true);
        when(update.getMessage()).thenReturn(message);
        try {
            bot.consume(update);
            org.assertj.core.api.Assertions.assertThat(stopped.get().getName()).isEqualTo("festiva.telegram.update");
            org.assertj.core.api.Assertions.assertThat(stopped.get().getError()).isInstanceOf(IllegalStateException.class);
            org.assertj.core.api.Assertions.assertThat(registry.getCurrentObservation()).isNull();
        } finally { bot.stop(); }
    }

    @Test
    void pollingBatchCannotCreateAnUnboundedQueue() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        CommandRouter router = mock(CommandRouter.class);
        MetricsSender metrics = mock(MetricsSender.class);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        when(router.route(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
            entered.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return null;
        });
        BirthdayBot bot = new BirthdayBot(router, mock(CallbackQueryHandler.class), client, "unused", metrics,
                mock(BotCommandsService.class), mock(com.festiva.state.UserStateService.class), mock(UserPreferenceService.class),
                new BotAbuseGuard(2000, 2000, 3, 20), io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        User user = mock(User.class);
        when(user.getId()).thenReturn(42L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(42L);
        Update update = mock(Update.class);
        when(update.hasMessage()).thenReturn(true);
        when(update.getMessage()).thenReturn(message);
        try {
            bot.consume(java.util.List.of(update));
            org.assertj.core.api.Assertions.assertThat(entered.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            bot.consume(java.util.Collections.nCopies(1000, update));
        } finally { release.countDown(); bot.stop(); }
        verify(router, org.mockito.Mockito.times(33)).route(update);
    }

    @Test
    void deniedCallbacksDoNotAcknowledgeOrReadPreferencesOrRoute() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        CommandRouter router = mock(CommandRouter.class);
        CallbackQueryHandler callbacks = mock(CallbackQueryHandler.class);
        MetricsSender metrics = mock(MetricsSender.class);
        UserPreferenceService preferences = mock(UserPreferenceService.class);
        BirthdayBot bot = new BirthdayBot(router, callbacks, client, "unused", metrics,
                mock(BotCommandsService.class), mock(com.festiva.state.UserStateService.class), preferences, new BotAbuseGuard(1, 100, 3, 20), io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        User user = mock(User.class);
        when(user.getId()).thenReturn(42L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(42L);
        Update first = mock(Update.class);
        when(first.hasMessage()).thenReturn(true);
        when(first.getMessage()).thenReturn(message);
        bot.consume(first);
        reset(client, router, callbacks, metrics, preferences);

        var callback = mock(org.telegram.telegrambots.meta.api.objects.CallbackQuery.class);
        when(callback.getFrom()).thenReturn(user);
        Update second = mock(Update.class);
        when(second.hasCallbackQuery()).thenReturn(true);
        when(second.getCallbackQuery()).thenReturn(callback);
        bot.consume(second);
        verifyNoInteractions(client, router, callbacks, metrics, preferences);
        bot.stop();
    }

    @Test
    void disabledPollingDoesNotRegisterWithTelegram() {
        TelegramClient client = mock(TelegramClient.class);
        BotCommandsService commands = mock(BotCommandsService.class);
        BirthdayBot bot = new BirthdayBot(null, null, client, "unused", null, commands, null, null, new BotAbuseGuard(30, 300, 3, 20), io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        ReflectionTestUtils.setField(bot, "pollingEnabled", false);
        bot.start();
        verifyNoInteractions(client, commands);
    }

    @Test
    void groupMessageIsRejectedBeforeCommandRouting() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        CommandRouter router = mock(CommandRouter.class);
        MetricsSender metrics = mock(MetricsSender.class);
        UserPreferenceService preferences = mock(UserPreferenceService.class);
        when(preferences.getLanguage(42L)).thenReturn(Lang.EN);
        BirthdayBot bot = new BirthdayBot(router, mock(CallbackQueryHandler.class), client,
                "unused", metrics, mock(BotCommandsService.class), mock(com.festiva.state.UserStateService.class), preferences, new BotAbuseGuard(30, 300, 3, 20), io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());

        User user = mock(User.class);
        when(user.getId()).thenReturn(42L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(-100L);
        Update update = mock(Update.class);
        when(update.hasMessage()).thenReturn(true);
        when(update.getMessage()).thenReturn(message);

        bot.consume(update);

        verify(router, never()).route(update);
        var captor = org.mockito.ArgumentCaptor.forClass(SendMessage.class);
        verify(client).execute(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().getText()).contains("private chat");
    }
    @Test void privateStartKeepsTheReplyKeyboardAndOffersSetupOnlyOnce() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        var router = mock(CommandRouter.class);
        var preferences = mock(UserPreferenceService.class);
        when(preferences.getLanguage(42L)).thenReturn(Lang.EN);
        when(preferences.beginHolidaySetup(42L, 1234)).thenReturn("fixture", (String) null);
        var bot = new BirthdayBot(router, mock(CallbackQueryHandler.class), client,
                "unused", mock(MetricsSender.class), mock(BotCommandsService.class), mock(com.festiva.state.UserStateService.class), preferences,
                new BotAbuseGuard(30, 300, 3, 20), io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        var message = new Message();
        message.setFrom(new User(42L, "Fixture", false));
        message.setChat(new org.telegram.telegrambots.meta.api.objects.chat.Chat(42L, "private"));
        message.setDate(1234);
        message.setText("/start");
        var update = new Update();
        update.setMessage(message);
        var welcome = com.festiva.command.MessageBuilder.html(42L, "Welcome", com.festiva.command.MessageBuilder.mainMenu(Lang.EN));
        when(router.route(update)).thenReturn(welcome);
        bot.consume(update);
        bot.consume(update);
        var sent = org.mockito.ArgumentCaptor.forClass(SendMessage.class);
        verify(client, org.mockito.Mockito.times(3)).execute(sent.capture());
        org.assertj.core.api.Assertions.assertThat(sent.getAllValues()).extracting(SendMessage::getText)
                .containsExactly("Welcome", com.festiva.i18n.Messages.get(Lang.EN, "holiday_setup"), "Welcome");
    }

    private static com.festiva.metrics.TelegramPollingMetrics pollingMetrics() {
        return new com.festiva.metrics.TelegramPollingMetrics(
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
    }

    @Test void aFailingMeterCannotTriggerAFallbackAfterASuccessfulReply() throws Exception {
        var client = mock(TelegramClient.class);
        var router = mock(CommandRouter.class);
        var metrics = mock(MetricsSender.class);
        var update = new Update();
        var message = new Message();
        message.setFrom(new User(42L, "Fixture", false));
        message.setChat(new org.telegram.telegrambots.meta.api.objects.chat.Chat(42L, "private"));
        message.setText("/help");
        update.setMessage(message);
        var reply = SendMessage.builder().chatId(42L).text("Help").build();
        when(router.route(update)).thenReturn(reply);
        org.mockito.Mockito.doThrow(new IllegalStateException("unavailable")).when(metrics)
                .sendMetrics(org.mockito.ArgumentMatchers.eq(update), org.mockito.ArgumentMatchers.eq("SUCCESS"),
                        org.mockito.ArgumentMatchers.anyLong());
        var bot = new BirthdayBot(router, mock(CallbackQueryHandler.class), client,
                "unused", metrics, mock(BotCommandsService.class), mock(com.festiva.state.UserStateService.class),
                mock(UserPreferenceService.class), new BotAbuseGuard(30, 300, 3, 20),
                io.micrometer.observation.ObservationRegistry.NOOP, pollingMetrics());
        bot.consume(update);
        verify(client).execute(reply);
        org.mockito.Mockito.verifyNoMoreInteractions(client);
    }
}
