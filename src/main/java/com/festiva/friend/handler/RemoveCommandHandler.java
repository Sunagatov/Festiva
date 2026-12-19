package com.festiva.friend.handler;

import com.festiva.command.CommandHandler;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.i18n.Lang;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class RemoveCommandHandler implements CommandHandler {

    private final FriendService friendService;
    private final UserPreferenceService userPreferenceService;

    @Override
    public String command() { return "/remove"; }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        var selection = FriendPicker.REMOVE.page(friendService.getFriendsSortedByDayMonth(userId), 0, lang);
        return MessageBuilder.html(chatId, selection.text, selection.markup);
    }
}
