package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.command.handler.BirthdayView;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.List;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class EditCallbackHandler {

    public static final String EDIT_PREFIX = "EDIT_";
    public static final String EDIT_FIELD_NAME = "EDIT_FIELD_NAME_";
    public static final String EDIT_FIELD_DATE = "EDIT_FIELD_DATE_";
    public static final String EDIT_FIELD_NOTIFY = "EDIT_FIELD_NOTIFY_";
    public static final String EDIT_FIELD_REL = "EDIT_FIELD_REL_";

    private final com.festiva.user.api.UserDateService dates;
    private final FriendService friendService;
    private final UserStateService userStateService;
    private final FriendWorkflowSessionService friendWorkflowSessionService;

    static String notificationAction(String id, boolean enabled) {
        return EDIT_FIELD_NOTIFY + (enabled ? "ON:" : "OFF:") + id;
    }

    public CallbackResult handleEditNotify(String data, long userId, Lang lang) {
        String[] parts = data.substring(EDIT_FIELD_NOTIFY.length()).split(":", 2);
        // A legacy toggle does not identify the user's intended final state.
        if (parts.length != 2 || !parts[0].matches("ON|OFF") || parts[1].isBlank())
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        boolean enabled = parts[0].equals("ON");
        Friend friend = friendService.setNotifications(parts[1], userId, enabled).orElse(null);
        if (friend == null)
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        return new CallbackResult(Messages.get(lang, Messages.EDIT_NOTIFY_TOGGLED, HtmlEscaper.escape(friend.getName()),
                Messages.get(lang, enabled ? Messages.NOTIFY_STATUS_ON : Messages.NOTIFY_STATUS_OFF)),
                MessageBuilder.editAndListMarkup(lang));
    }

    public CallbackResult handleEditFieldName(String data, long userId, Lang lang) {
        String id = data.substring(EDIT_FIELD_NAME.length());
        Friend friend = friendService.findOwnedFriend(id, userId).orElse(null);
        if (friend == null)
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        friendWorkflowSessionService.setPendingName(userId, friend.getName());
        friendWorkflowSessionService.setPendingId(userId, id);
        userStateService.setState(userId, BotState.WAITING_FOR_EDIT_NAME);
        String escapedName = HtmlEscaper.escape(friend.getName());
        String currentName = lang == Lang.RU ? "Текущее имя: <b>" + escapedName + "</b>" : "Current name: <b>" + escapedName + "</b>";
        return new CallbackResult(Messages.get(lang, Messages.EDIT_ENTER_NAME, escapedName) + "\n" + currentName,
                FriendCards.back(EDIT_PREFIX + id, lang));
    }

    public CallbackResult handleEditFieldDate(String data, long userId, Lang lang) {
        String id = data.substring(EDIT_FIELD_DATE.length());
        Friend friend = friendService.findOwnedFriend(id, userId).orElse(null);
        if (friend == null)
            return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        friendWorkflowSessionService.setPendingName(userId, friend.getName());
        friendWorkflowSessionService.setPendingId(userId, id);
        int year = dates.todayFor(userId).getYear();
        int offset = DatePickerKeyboard.initialOffset(year);
        friendWorkflowSessionService.setYearPageOffset(userId, offset);
        userStateService.setState(userId, BotState.WAITING_FOR_EDIT_DATE);
        return new CallbackResult(Messages.get(lang, Messages.DATE_PICK_YEAR, HtmlEscaper.escape(friend.getName())),
                DatePickerKeyboard.yearKeyboard(offset, lang, year, EDIT_PREFIX + id));
    }

    public CallbackResult handleEditSelect(String data, long userId, Lang lang) {
        String id = data.substring(EDIT_PREFIX.length());
        Friend found = friendService.findOwnedFriend(id, userId).orElse(null);
        if (found == null) return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
        userStateService.clearState(userId);
        return menu(found, lang, FriendCards.LIST);
    }

    CallbackResult menu(Friend found, Lang lang, String origin) {
        String id = found.getId();
        String name = found.getName();
        String currentDate = MessageBuilder.compactDate(found);
        String relationship = found.getRelationship() != null ? HtmlEscaper.escape(found.relationshipLabel(lang)) : ("—");
        boolean notifyOn = found.isNotifyEnabled();
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder().keyboard(List.of(
                new InlineKeyboardRow(
                        InlineKeyboardButton.builder().text(Messages.get(lang, Messages.EDIT_FIELD_NAME_BTN)).callbackData(EDIT_FIELD_NAME + id).build(),
                        InlineKeyboardButton.builder().text(Messages.get(lang, Messages.EDIT_FIELD_DATE_BTN)).callbackData(EDIT_FIELD_DATE + id).build()),
                new InlineKeyboardRow(
                        InlineKeyboardButton.builder().text(Messages.get(lang, Messages.EDIT_FIELD_REL_BTN)).callbackData(EDIT_FIELD_REL + id).build(),
                        InlineKeyboardButton.builder().text(notifyOn ? Messages.get(lang, Messages.EDIT_NOTIFS_ON) : Messages.get(lang, Messages.EDIT_NOTIFS_OFF)).callbackData(notificationAction(id, !notifyOn)).build()),
                new InlineKeyboardRow(BirthdayView.button(
                        FriendService.validUsername(found.getTelegramUsername()) ? "@" + found.getTelegramUsername()
                                : Messages.get(lang, "username"), "FC:user:" + id + ":" + origin),
                        BirthdayView.button(Messages.get(lang, "note"), "FC:note:" + id + ":" + origin)),
                new InlineKeyboardRow(BirthdayView.button(Messages.get(lang, "erase"), "REMOVE_" + id)),
                new InlineKeyboardRow(BirthdayView.button(Messages.get(lang, Messages.MORE_BACK_BTN),
                        FriendCards.open(found, origin)))
        )).build();
        String summary = lang == Lang.RU
                ? "\n\n💞 Сейчас: <b>" + relationship + "</b>\n🔔 Напоминания: <b>" + Messages.get(lang, notifyOn ? Messages.NOTIFY_STATUS_ON : Messages.NOTIFY_STATUS_OFF) + "</b>"
                : "\n\n💞 Current: <b>" + relationship + "</b>\n🔔 Reminders: <b>" + Messages.get(lang, notifyOn ? Messages.NOTIFY_STATUS_ON : Messages.NOTIFY_STATUS_OFF) + "</b>";
        return new CallbackResult(Messages.get(lang, Messages.EDIT_CHOOSE_FIELD, HtmlEscaper.escape(name), currentDate) + summary, markup);
    }
}
