package com.festiva.command;

import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserPreferenceService;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@SuppressWarnings("unused")
public class CommandRouter {

    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final Map<String, CommandHandler> handlers;
    private final Map<BotState, StatefulCommandHandler> statefulHandlers;
    private final CommandHandler defaultHandler;

    public CommandRouter(UserStateService userStateService,
                         UserPreferenceService userPreferenceService,
                         List<CommandHandler> allHandlers) {
        this.userStateService = userStateService;
        this.userPreferenceService = userPreferenceService;
        this.handlers = allHandlers.stream()
                .filter(h -> h.command() != null)
                .collect(Collectors.toMap(CommandHandler::command, Function.identity()));
        this.statefulHandlers = allHandlers.stream()
                .filter(h -> h instanceof StatefulCommandHandler)
                .map(h -> (StatefulCommandHandler) h)
                .flatMap(h -> h.handledStates().stream().map(state -> Map.entry(state, h)))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        this.defaultHandler = allHandlers.stream()
                .filter(h -> h.command() == null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No default command handler registered"));
    }

    public SendMessage route(Update update) {
        if (!update.hasMessage()) return null;
        if (!update.getMessage().hasText() && !update.getMessage().hasDocument()) return null;
        if (update.getMessage().getFrom() == null) return null;

        long userId = update.getMessage().getFrom().getId();
        BotState state = userStateService.getState(userId);

        if (update.getMessage().hasDocument()) return routeDocument(update, userId, state);
        return routeText(update, userId, state);
    }

    private SendMessage routeDocument(Update update, long userId, BotState state) {
        if (state == BotState.IDLE) return null;
        var handler = statefulHandlers.get(state);
        if (handler != null && (state == BotState.WAITING_FOR_BULK_ADD || state == BotState.WAITING_FOR_ICS_FILE)) {
            return handler.handleState(update);
        }
        return MessageBuilder.html(update.getMessage().getChatId(),
                Messages.get(userPreferenceService.getLanguage(userId), Messages.USE_BUTTONS));
    }

    private SendMessage routeText(Update update, long userId, BotState state) {
        String text = update.getMessage().getText().trim();
        String command = Navigation.commandToken(text);

        if ("/cancel".equals(command)) {
            return handlers.getOrDefault(command, defaultHandler).handle(update);
        }

        if (handlers.containsKey(command)) {
            userStateService.clearState(userId);
            return handlers.get(command).handle(update);
        }

        String mappedCommand = MessageBuilder.LABEL_TO_COMMAND.get(text);
        if (mappedCommand != null) {
            userStateService.clearState(userId);
            if (mappedCommand.startsWith("NAV:")) {
                var screen = Navigation.menu(mappedCommand, userPreferenceService.getLanguage(userId));
                return MessageBuilder.html(update.getMessage().getChatId(), screen.text, screen.markup);
            }
            return handlers.getOrDefault(mappedCommand, defaultHandler).handle(update);
        }

        StatefulCommandHandler h = statefulHandlers.get(state);
        if (h != null) {
            return h.handleState(update);
        }

        if (state != BotState.IDLE) {
            return MessageBuilder.html(update.getMessage().getChatId(),
                    Messages.get(userPreferenceService.getLanguage(userId), Messages.USE_BUTTONS));
        }

        return handlers.getOrDefault(command, defaultHandler).handle(update);
    }
}
