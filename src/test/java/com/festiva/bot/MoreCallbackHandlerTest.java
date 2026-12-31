package com.festiva.bot;

import com.festiva.command.CommandHandler;
import com.festiva.command.CommandRouter;
import com.festiva.command.handler.DefaultCommandHandler;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.UserStateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MoreCallbackHandler")
@SuppressWarnings("unused")
class MoreCallbackHandlerTest extends MessagesTestSupport {

    private MoreCallbackHandler withHandler(CommandHandler handler, UserStateService states) {
        var preferences = mock(UserPreferenceService.class);
        var router = new CommandRouter(states, preferences, List.of(handler, new DefaultCommandHandler(preferences)));
        return new MoreCallbackHandler(router, states);
    }

    @Test
    @DisplayName("more callback → dispatches to existing command handler")
    void handle_dispatchesToExistingHandler() {
        CommandHandler searchHandler = mock(CommandHandler.class);
        when(searchHandler.command()).thenReturn("/search");
        when(searchHandler.handle(any())).thenReturn(SendMessage.builder().chatId(1L).text("search").build());

        UserStateService userStateService = mock(UserStateService.class);
        MoreCallbackHandler handler = withHandler(searchHandler, userStateService);

        CallbackResult result = handler.handle(MoreCommandHandler.CALLBACK_SEARCH, 1L, Lang.EN);

        verify(searchHandler).handle(any());
        verify(userStateService).clearState(1L);
        assertThat(result.sendMessage).isNotNull();
        assertThat(result.sendMessage.getText()).isEqualTo("search");
    }

    @Test
    @DisplayName("export callback with side-effect-only handler → returns to data and privacy")
    void handle_exportReturnsToData() {
        CommandHandler exportHandler = mock(CommandHandler.class);
        when(exportHandler.command()).thenReturn("/export");
        when(exportHandler.handle(any())).thenReturn(null);

        UserStateService userStateService = mock(UserStateService.class);
        MoreCallbackHandler handler = withHandler(exportHandler, userStateService);

        CallbackResult result = handler.handle(MoreCommandHandler.CALLBACK_EXPORT, 1L, Lang.EN);

        verify(exportHandler).handle(any());
        verify(userStateService).clearState(1L);
        assertThat(result.text).contains(Messages.get(Lang.EN, "nav_data"));
        assertThat(result.markup).isEqualTo(com.festiva.command.Navigation.menu("NAV:data", Lang.EN).markup);
    }

    @Test
    @DisplayName("back callback → returns more hub without dispatching to a handler")
    void handle_backReturnsMoreHub() {
        CommandHandler searchHandler = mock(CommandHandler.class);
        when(searchHandler.command()).thenReturn("/search");

        UserStateService userStateService = mock(UserStateService.class);
        MoreCallbackHandler handler = withHandler(searchHandler, userStateService);

        CallbackResult result = handler.handle(MoreCommandHandler.CALLBACK_BACK, 1L, Lang.EN);

        verify(searchHandler, never()).handle(any());
        verify(userStateService).clearState(1L);
        assertThat(result.text).contains(Messages.get(Lang.EN, Messages.MORE_HEADER));
        assertThat(result.markup).isEqualTo(MoreCommandHandler.keyboard(Lang.EN));
    }
}
