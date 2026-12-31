package com.festiva.command.handler;

import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class HelpCommandHandler implements CommandHandler {

    private final UserPreferenceService userPreferenceService;

    @Override
    public String command() {
        return "/menu";
    }

    @Override
    public SendMessage handle(Update update) {
        long userId = update.getMessage().getFrom().getId();

        var lang = userPreferenceService.getLanguage(userId);
        return MessageBuilder.html(update.getMessage().getChatId(),
                MessageBuilder.help(lang), MessageBuilder.mainMenu(lang));
    }
}
