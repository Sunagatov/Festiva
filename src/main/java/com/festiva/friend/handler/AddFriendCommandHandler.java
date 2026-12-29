package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.Set;

import static com.festiva.command.handler.BirthdayView.button;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class AddFriendCommandHandler implements StatefulCommandHandler {

    private final FriendService friendService;
    private final UserDateService dates;
    private final DatePickerCallbackHandler picker;
    private final UserStateService userStateService;
    private final FriendWorkflowSessionService friendWorkflowSessionService;
    private final UserPreferenceService userPreferenceService;

    @Override
    public String command() {
        return "/add";
    }

    @Override
    public Set<BotState> handledStates() {
        return Set.of(BotState.WAITING_FOR_ADD_FRIEND_NAME, BotState.WAITING_FOR_ADD_FRIEND_DATE, BotState.WAITING_FOR_EDIT_DATE,
                BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP, BotState.WAITING_FOR_ADD_CUSTOM_RELATIONSHIP,
                BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP);
    }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);

        if (friendService.getFriends(userId).size() >= FriendService.FRIEND_CAP) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.FRIEND_CAP, FriendService.FRIEND_CAP));
        }

        userStateService.setState(userId, BotState.WAITING_FOR_ADD_FRIEND_NAME);
        String input = update.getMessage().getText();
        if (input != null && input.stripLeading().startsWith("/")) {
            // The router has already matched /add, including Telegram's @bot suffix.
            String[] parts = input.strip().split("\\s+", 2);
            if (parts.length == 2) return accept(chatId, userId, lang, parts[1]);
        }
        return MessageBuilder.html(chatId, Messages.get(lang, Messages.ENTER_NAME), com.festiva.command.Navigation.backMarkup(lang, "NAV:add"));
    }

    @Override
    public SendMessage handleState(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);

        BotState state = userStateService.getState(userId);
        if (state == BotState.WAITING_FOR_ADD_CUSTOM_RELATIONSHIP || state == BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP) {
            var result = picker.customRelationship(userId, lang, state, update.getMessage().getText());
            return MessageBuilder.html(chatId, result.text, result.markup);
        }
        if (state == BotState.WAITING_FOR_ADD_FRIEND_DATE || state == BotState.WAITING_FOR_EDIT_DATE) {
            var result = picker.typedDate(userId, lang, update.getMessage().getText());
            return MessageBuilder.html(chatId, result.text, result.markup);
        }
        if (state != BotState.WAITING_FOR_ADD_FRIEND_NAME) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.USE_BUTTONS));
        }

        String input = update.getMessage().getText();
        return input == null ? MessageBuilder.html(chatId, Messages.get(lang, Messages.ENTER_NAME))
                : accept(chatId, userId, lang, input.trim());
    }

    private SendMessage accept(long chatId, long userId, Lang lang, String name) {
        if (name.startsWith("/")) return MessageBuilder.html(chatId, Messages.get(lang, Messages.ENTER_NAME), com.festiva.command.Navigation.backMarkup(lang, "NAV:add"));
        if (name.matches("(?s).*\\d.*")) {
            if (name.length() > 180) return MessageBuilder.html(chatId, Messages.get(lang, "quick_invalid"));
            try {
                Friend draft = QuickBirthday.parse(name, dates.todayFor(userId));
                if (draft != null) {
                    String token = friendWorkflowSessionService.preview(userId, draft);
                    userStateService.setState(userId, BotState.WAITING_FOR_QUICK_CONFIRM);
                    String preview = Messages.get(lang, "quick_preview") + "\n\n" + FriendCards.summary(draft, lang);
                    if (friendService.friendExists(userId, draft.getName()))
                        preview += "\n" + Messages.get(lang, "namesake");
                    return MessageBuilder.html(chatId, preview, InlineKeyboardMarkup.builder().keyboard(java.util.List.of(
                            new InlineKeyboardRow(button(Messages.get(lang, "save"), "QA:save:" + token)),
                            new InlineKeyboardRow(button(Messages.get(lang, "change"), "QA:edit:" + token),
                                    button(Messages.get(lang, "cancel_btn"), "QA:cancel:" + token)))).build());
                }
            } catch (IllegalArgumentException invalid) {
                return MessageBuilder.html(chatId, Messages.get(lang, "quick_invalid"));
            }
        }

        if (name.isBlank() || name.indexOf('\0') >= 0) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.NAME_EMPTY));
        }
        if (name.length() > 100) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.NAME_TOO_LONG));
        }
        String warning = friendService.friendExists(userId, name)
                ? Messages.get(lang, Messages.NAME_EXISTS, HtmlEscaper.escape(name)) + "\n" + Messages.get(lang, "namesake") + "\n" : "";

        friendWorkflowSessionService.setPendingName(userId, name);
        int year = dates.todayFor(userId).getYear();
        int offset = DatePickerKeyboard.initialOffset(year);
        friendWorkflowSessionService.setYearPageOffset(userId, offset);
        userStateService.setState(userId, BotState.WAITING_FOR_ADD_FRIEND_DATE);
        return MessageBuilder.html(chatId,
                warning + Messages.get(lang, Messages.DATE_PICK_YEAR, HtmlEscaper.escape(name)),
                DatePickerKeyboard.yearKeyboard(offset, lang, year, "NAV:birthday"));
    }

    public CallbackResult confirm(String data, long user, Lang lang) {
        String[] parts = data.split(":", -1);
        if (parts.length != 3 || userStateService.getState(user) != BotState.WAITING_FOR_QUICK_CONFIRM)
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        Friend draft = friendWorkflowSessionService.draft(user, parts[2]);
        if (draft == null || !Set.of("edit", "cancel", "save").contains(parts[1]))
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        userStateService.clearState(user);
        if ("cancel".equals(parts[1])) return new CallbackResult(Messages.get(lang, Messages.CANCEL_ACTIVE), null);
        if ("edit".equals(parts[1])) {
            userStateService.setState(user, BotState.WAITING_FOR_ADD_FRIEND_NAME);
            return new CallbackResult(Messages.get(lang, Messages.ENTER_NAME), com.festiva.command.Navigation.backMarkup(lang, "NAV:add"));
        }
        if (draft.hasYear() && draft.getBirthDate().isAfter(dates.todayFor(user)))
            return new CallbackResult(Messages.get(lang, Messages.DATE_FUTURE_ERROR), null);
        if (friendService.getFriends(user).size() >= FriendService.FRIEND_CAP)
            return new CallbackResult(Messages.get(lang, Messages.FRIEND_CAP, FriendService.FRIEND_CAP), null);
        try {
            friendService.addBirthday(user, draft);
        } catch (IllegalArgumentException duplicate) {
            return new CallbackResult(Messages.get(lang, "duplicate_birthday"), MessageBuilder.addAndListMarkup(lang));
        }
        return new CallbackResult(Messages.get(lang, "saved") + "\n" + FriendCards.summary(draft, lang),
                FriendCards.buttons(MessageBuilder.addAndListMarkup(lang), java.util.List.of(draft), FriendCards.LIST));
    }
}
