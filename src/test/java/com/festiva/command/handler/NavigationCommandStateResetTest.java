package com.festiva.command.handler;

import com.festiva.command.CommandRouter;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserLanguageCallbackService;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Navigation command state reset")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class NavigationCommandStateResetTest extends MessagesTestSupport {

    @Mock UserStateService userStateService;
    @Mock UserPreferenceService userPreferenceService;
    @Mock UserLanguageCallbackService userLanguageCallbackService;

    @ParameterizedTest
    @ValueSource(strings = {"/start", "/menu", "/help", "/about", "/language", "/more", "/supportproject",
            "☰ More", "☰ Ещё"})
    void navigationResetsOnceBeforeRendering(String command) {
        var menu = new HelpCommandHandler(userPreferenceService);
        var router = new CommandRouter(userStateService, userPreferenceService, List.of(
                new DefaultCommandHandler(userPreferenceService), menu, new HelpAliasCommandHandler(menu),
                new StartCommandHandler(userPreferenceService),
                new AboutCommandHandler(userPreferenceService),
                new LanguageCommandHandler(userPreferenceService, userLanguageCallbackService),
                new MoreCommandHandler(userPreferenceService),
                new SupportProjectCommandHandler(userPreferenceService)));
        when(userPreferenceService.getLanguage(1L)).thenReturn(Lang.EN);
        var message = new Message();
        message.setFrom(new User(1L, "Fixture", false));
        message.setChat(new Chat(1L, "private"));
        message.setText(command);
        var update = new Update();
        update.setMessage(message);

        assertThat(router.route(update)).isNotNull();
        verify(userStateService).clearState(1L);
        var calls = inOrder(userStateService, userPreferenceService);
        calls.verify(userStateService).clearState(1L);
        calls.verify(userPreferenceService).getLanguage(1L);
    }

    @Test
    @DisplayName("/help delegates to the menu handler")
    void helpDelegatesToMenuHandler() {
        Update update = mock(Update.class);
        HelpCommandHandler helpHandler = mock(HelpCommandHandler.class);
        HelpAliasCommandHandler aliasHandler = new HelpAliasCommandHandler(helpHandler);

        aliasHandler.handle(update);

        verify(helpHandler).handle(update);
    }
}
