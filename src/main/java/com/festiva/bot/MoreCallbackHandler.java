package com.festiva.bot;

import com.festiva.command.Navigation;
import com.festiva.command.CommandRouter;
import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.UserStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;

@Component
@RequiredArgsConstructor
public class MoreCallbackHandler {

    private final CommandRouter router;
    private final UserStateService userStateService;

    CallbackResult handle(String data, long userId, Lang lang) {
        if (data.startsWith("NAV:")) {
            CallbackResult screen = Navigation.menu(data, lang);
            if (screen != null) {
                userStateService.clearState(userId);
                return screen;
            }
        }
        if (MoreCommandHandler.CALLBACK_BACK.equals(data)) {
            userStateService.clearState(userId);
            return new CallbackResult(Messages.get(lang, Messages.MORE_HEADER), MoreCommandHandler.keyboard(lang));
        }

        String command = MoreCommandHandler.commandForCallback(data);
        if (command == null) {
            return null;
        }

        SendMessage response = router.route(syntheticUpdate(userId, command));
        if (response == null && data.equals(MoreCommandHandler.CALLBACK_EXPORT)) return Navigation.menu("NAV:data", lang);
        if (response == null) {
            return new CallbackResult(Messages.get(lang, Messages.MORE_HEADER), MoreCommandHandler.keyboard(lang));
        }
        return new CallbackResult(response);
    }

    private Update syntheticUpdate(long userId, String command) {
        User user = new User(userId, "Festiva", false);
        Chat chat = new Chat(userId, "private");

        Message message = new Message();
        message.setChat(chat);
        message.setText(command);
        message.setFrom(user);

        Update update = new Update();
        update.setMessage(message);
        return update;
    }
}
