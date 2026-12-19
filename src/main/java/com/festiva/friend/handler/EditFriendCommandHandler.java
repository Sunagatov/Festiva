package com.festiva.friend.handler;

import com.festiva.command.MessageBuilder;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.util.Set;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class EditFriendCommandHandler implements StatefulCommandHandler {

    private final FriendService friendService;
    private final FriendCardHandler cards;
    private final UserStateService userStateService;
    private final FriendWorkflowSessionService friendWorkflowSessionService;
    private final UserPreferenceService userPreferenceService;

    @Override
    public String command() { return "/edit"; }

    @Override
    public Set<BotState> handledStates() { return Set.of(BotState.WAITING_FOR_EDIT_NAME, BotState.WAITING_FOR_NOTE, BotState.WAITING_FOR_USERNAME); }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        var selection = FriendPicker.EDIT.page(friendService.getFriendsSortedByDayMonth(userId), 0, lang);
        return MessageBuilder.html(chatId, selection.text, selection.markup);
    }

    @Override
    public SendMessage handleState(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        BotState state = userStateService.getState(userId);
        if (state == BotState.WAITING_FOR_USERNAME || state == BotState.WAITING_FOR_NOTE)
            return cards.input(userId, lang, update.getMessage().getText(), state);
        String newName = update.getMessage().getText().trim();
        String id = friendWorkflowSessionService.getPendingId(userId);
        String oldName = friendWorkflowSessionService.getPendingName(userId);

        if (id == null || oldName == null || oldName.isBlank()) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.SESSION_EXPIRED));
        }
        if (newName.isBlank()) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.NAME_EMPTY));
        }
        if (newName.length() > 100) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.NAME_TOO_LONG));
        }

        Friend currentFriend = friendService.findOwnedFriend(id, userId).orElse(null);
        if (currentFriend == null) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.SESSION_EXPIRED));
        }

        if (friendService.friendExists(userId, newName) && !newName.equalsIgnoreCase(currentFriend.getName())) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.NAME_EXISTS, HtmlEscaper.escape(newName)));
        }

        friendService.updateFriendNameById(id, userId, newName);
        userStateService.clearState(userId);
        return MessageBuilder.html(chatId, Messages.get(lang, Messages.EDIT_NAME_DONE, HtmlEscaper.escape(newName)), MessageBuilder.editAndListMarkup(lang));
    }
}
