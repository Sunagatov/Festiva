package com.festiva.bot;

import com.festiva.i18n.Lang;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BotCommandsServiceTest extends com.festiva.i18n.MessagesTestSupport {

    @Test
    void registersDefaultEnglishAndRussianCommandMenus() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        BotCommandsProvider provider = mock(BotCommandsProvider.class);
        when(provider.getCommandsForLanguage(any())).thenReturn(List.of());
        BotCommandsService service = new BotCommandsService(client, provider);

        service.registerGlobalCommands();

        var captor = org.mockito.ArgumentCaptor.forClass(SetMyCommands.class);
        verify(client, times(3)).execute(captor.capture());
        assertThat(captor.getAllValues()).extracting(SetMyCommands::getLanguageCode)
                .containsExactly(null, Lang.EN.code(), Lang.RU.code());
        var descriptions = org.mockito.ArgumentCaptor.forClass(
                org.telegram.telegrambots.meta.api.methods.description.SetMyShortDescription.class);
        verify(client, times(3)).execute(descriptions.capture());
        assertThat(descriptions.getAllValues()).allSatisfy(description -> {
            assertThat(description.getShortDescription()).contains(com.festiva.command.MessageBuilder.COFFEE_URL);
            assertThat(description.getShortDescription().length()).isLessThanOrEqualTo(120);
        });
    }

    @Test
    void refreshesExistingChatMenusOnceAndAfterLanguageChanges() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        when(client.execute(any(SetMyCommands.class))).thenReturn(true);
        BotCommandsService service = new BotCommandsService(client, new BotCommandsProvider());
        service.ensureCommandsForUser(42L, Lang.EN);
        service.ensureCommandsForUser(42L, Lang.EN);
        service.ensureCommandsForUser(42L, Lang.RU);
        var captor = org.mockito.ArgumentCaptor.forClass(SetMyCommands.class);
        verify(client, times(2)).execute(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(menu ->
                assertThat(menu.getCommands()).extracting(command -> command.getCommand())
                        .contains("supportproject"));
        assertThat(captor.getValue().getCommands()).anySatisfy(command -> {
            assertThat(command.getCommand()).isEqualTo("supportproject");
            assertThat(command.getDescription()).contains("Поддержать проект");
        });
    }

    @Test
    void cachesOnlyConfirmedChangesAndKeepsFailuresPrivate() throws Exception {
        TelegramClient client = mock(TelegramClient.class);
        when(client.execute(any(SetMyCommands.class))).thenReturn(false).thenReturn(null)
                .thenThrow(new org.telegram.telegrambots.meta.exceptions.TelegramApiException("private detail"))
                .thenThrow(new IllegalStateException("private detail")).thenReturn(true);
        var service = new BotCommandsService(client, new BotCommandsProvider());
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(BotCommandsService.class);
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        try {
            for (int i = 0; i < 6; i++) service.ensureCommandsForUser(987654321L, Lang.EN);
            verify(client, times(5)).execute(any(SetMyCommands.class));
            assertThat(events.list).hasSize(4).allSatisfy(event -> {
                assertThat(event.getFormattedMessage()).isEqualTo("bot_commands_update_failed");
                assertThat(event.getThrowableProxy()).isNull();
                assertThat(String.valueOf(event.getKeyValuePairs())).doesNotContain("987654321", "private detail");
            });
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
    }
}
