package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.StringJoiner;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class DatePickerCallbackHandler {

    public static final String RELATIONSHIP_PREFIX = "RELATIONSHIP_";
    public static final String EDIT_REL_PREFIX = "EDIT_REL_";
    private static final String LIST_SORT_DATE = "LIST_SORT_DATE";

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final FriendWorkflowSessionService friendWorkflowSessionService;
    private final UserDateService userDateService;

    private org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup years(long user, Lang lang, int offset) {
        String id = friendWorkflowSessionService.getPendingId(user);
        return DatePickerKeyboard.yearKeyboard(offset, lang, userDateService.todayFor(user).getYear(),
                id == null ? "NAV:birthday" : EditCallbackHandler.EDIT_PREFIX + id);
    }

    CallbackResult typedDate(long user, Lang lang, String text) {
        var session = friendWorkflowSessionService;
        String name = session.getPendingName(user);
        if (name == null) return sessionExpired(lang);
        var match = java.util.regex.Pattern.compile("(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{4}))?").matcher(text.strip());
        if (match.matches()) {
            int day = Integer.parseInt(match.group(1));
            int month = Integer.parseInt(match.group(2));
            Integer year = match.group(3) == null ? null : Integer.valueOf(match.group(3));
            if (day > 0 && month >= 1 && month <= 12 && (year == null || year > 0)
                    && day <= java.time.YearMonth.of(year == null ? 2000 : year, month).lengthOfMonth()) {
                session.setPendingYear(user, year);
                session.setPendingMonth(user, month);
                return finishDate(user, lang, day, true);
            }
        }
        return new CallbackResult(Messages.get(lang, "typed_date_error") + "\n"
                + Messages.get(lang, Messages.DATE_PICK_YEAR, HtmlEscaper.escape(name)),
                years(user, lang, session.getYearPageOffset(user)));
    }

    public CallbackResult handleYearPage(String data, long userId, Lang lang) {
        Integer offset = parseInteger(data.substring(DatePickerKeyboard.DATE_YEAR_PAGE_PREFIX.length()),
                "callback.date.year.page.parse.failed", data);
        if (offset == null || offset < 0 || offset > userDateService.todayFor(userId).getYear() - 8) {
            return sessionExpired(lang);
        }

        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setYearPageOffset(userId, offset);
        return new CallbackResult(Messages.get(lang, Messages.DATE_PICK_YEAR, HtmlEscaper.escape(name)),
                years(userId, lang, offset));
    }

    public CallbackResult handleYearPick(String data, long userId, Lang lang) {
        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) {
            return sessionExpired(lang);
        }

        Integer year = parseInteger(data.substring(DatePickerKeyboard.DATE_YEAR_PREFIX.length()),
                "callback.date.year.parse.failed", data);
        if (year == null || year <= 0 || year > userDateService.todayFor(userId).getYear()) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setPendingYear(userId, year);
        return new CallbackResult(datePrompt(lang, Messages.DATE_PICK_MONTH, name, year, null),
                DatePickerKeyboard.monthKeyboard(lang, friendWorkflowSessionService.getYearPageOffset(userId)));
    }

    public CallbackResult handleSkipYear(long userId, Lang lang) {
        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setPendingYear(userId, null);
        return new CallbackResult(datePrompt(lang, Messages.DATE_PICK_MONTH, name, null, null),
                DatePickerKeyboard.monthKeyboard(lang, friendWorkflowSessionService.getYearPageOffset(userId)));
    }

    public CallbackResult handleMonthPick(String data, long userId, Lang lang) {
        Integer month = parseInteger(data.substring(DatePickerKeyboard.DATE_MONTH_PREFIX.length()),
                "callback.date.month.parse.failed", data);
        if (month == null || month < 1 || month > 12) {
            return sessionExpired(lang);
        }

        Integer year = friendWorkflowSessionService.getPendingYear(userId);
        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setPendingMonth(userId, month);

        int yearForDayPicker = year != null ? year : 2000;
        return new CallbackResult(datePrompt(lang, Messages.DATE_PICK_DAY, name, year, month),
                DatePickerKeyboard.dayKeyboard(yearForDayPicker, month, lang));
    }

    public CallbackResult handleDayPick(String data, long userId, Lang lang) {
        Integer day = parseInteger(data.substring(DatePickerKeyboard.DATE_DAY_PREFIX.length()),
                "callback.date.day.parse.failed", data);
        return finishDate(userId, lang, day, false);
    }

    private CallbackResult finishDate(long userId, Lang lang, Integer day, boolean typed) {
        Integer year = friendWorkflowSessionService.getPendingYear(userId);
        Integer month = friendWorkflowSessionService.getPendingMonth(userId);
        String name = friendWorkflowSessionService.getPendingName(userId);
        String id = friendWorkflowSessionService.getPendingId(userId);

        if (day == null || month == null || name == null) {
            return sessionExpired(lang);
        }

        if (year != null) {
            try {
                LocalDate birthDate = LocalDate.of(year, month, day);
                if (birthDate.isAfter(userDateService.todayFor(userId))) {
                    return new CallbackResult(Messages.get(lang, Messages.DATE_FUTURE_ERROR),
                            DatePickerKeyboard.dayKeyboard(year, month, lang));
                }
            } catch (java.time.DateTimeException e) {
                log.atDebug()
                        .setMessage("callback_date_invalid")
                        .log();
                return new CallbackResult(Messages.get(lang, Messages.DATE_FUTURE_ERROR),
                        DatePickerKeyboard.dayKeyboard(year, month, lang));
            }
        } else {
            try {
                java.time.MonthDay birthday = java.time.MonthDay.of(month, day);
                month = birthday.getMonthValue();
                day = birthday.getDayOfMonth();
            } catch (java.time.DateTimeException e) {
                log.atDebug()
                        .setMessage("callback_month_day_invalid")
                        .log();
                return new CallbackResult(Messages.get(lang, Messages.DATE_FUTURE_ERROR),
                        DatePickerKeyboard.dayKeyboard(2000, month, lang));
            }
        }

        if (userStateService.getState(userId) == BotState.WAITING_FOR_EDIT_DATE) {
            if (id == null) {
                return sessionExpired(lang);
            }

            try {
                friendService.updateFriendDateById(id, userId, year, month, day);
            } catch (IllegalArgumentException e) {
                log.atDebug()
                        .setMessage("callback_date_edit_rejected")
                        .addKeyValue("hasYear", year != null)
                        .log();
                return new CallbackResult(Messages.get(lang, "duplicate_birthday"),
                        DatePickerKeyboard.dayKeyboard(year != null ? year : 2000, month, lang));
            }

            userStateService.clearState(userId);
            return new CallbackResult(Messages.get(lang, Messages.EDIT_DATE_DONE, HtmlEscaper.escape(name)), MessageBuilder.editAndListMarkup(lang));
        }

        friendWorkflowSessionService.setPendingYear(userId, year);
        friendWorkflowSessionService.setPendingMonth(userId, month);
        friendWorkflowSessionService.setPendingDay(userId, day);
        userStateService.setState(userId, BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP);
        friendWorkflowSessionService.setTypedDate(userId, typed);
        return relationshipHome(userId, lang, false);
    }

    private CallbackResult relationshipHome(long user, Lang lang, boolean edit) {
        var session = friendWorkflowSessionService;
        String name = session.getPendingName(user);
        if (!edit) name += "\n🎂 " + formatBirthDate(lang, session.getPendingYear(user),
                session.getPendingMonth(user), session.getPendingDay(user));
        String back = edit ? EditCallbackHandler.EDIT_PREFIX + session.getPendingId(user) : "ADD_DATE_BACK";
        return RelationshipKeyboard.home(lang, name, edit ? EDIT_REL_PREFIX : RELATIONSHIP_PREFIX, back);
    }

    public CallbackResult previousStep(long user, Lang lang, boolean custom) {
        var state = userStateService.getState(user);
        var session = friendWorkflowSessionService;
        if (session.getPendingName(user) == null) return sessionExpired(lang);
        if (custom) {
            boolean edit = state == BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP;
            if (!edit && state != BotState.WAITING_FOR_ADD_CUSTOM_RELATIONSHIP) return sessionExpired(lang);
            userStateService.setState(user, edit ? BotState.WAITING_FOR_EDIT_RELATIONSHIP : BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP);
            return relationshipHome(user, lang, edit);
        }
        if (state != BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP) return sessionExpired(lang);
        userStateService.setState(user, BotState.WAITING_FOR_ADD_FRIEND_DATE);
        if (session.typedDate(user))
            return handleBackToYear(DatePickerKeyboard.DATE_BACK_TO_YEAR + "_" + session.getYearPageOffset(user), user, lang);
        return handleMonthPick(DatePickerKeyboard.DATE_MONTH_PREFIX + session.getPendingMonth(user), user, lang);
    }

    public CallbackResult handleBackToYear(String data, long userId, Lang lang) {
        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) {
            return sessionExpired(lang);
        }

        Integer offset = parseInteger(data.substring(DatePickerKeyboard.DATE_BACK_TO_YEAR.length() + 1),
                "callback.date.back.year.parse.failed", data);
        if (offset == null || offset < 0 || offset > userDateService.todayFor(userId).getYear() - 8) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setYearPageOffset(userId, offset);
        friendWorkflowSessionService.setPendingYear(userId, null);
        return new CallbackResult(Messages.get(lang, Messages.DATE_PICK_YEAR, HtmlEscaper.escape(name)),
                years(userId, lang, offset));
    }

    public CallbackResult handleBackToMonth(long userId, Lang lang) {
        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setPendingMonth(userId, null);
        return new CallbackResult(datePrompt(lang, Messages.DATE_PICK_MONTH, name, friendWorkflowSessionService.getPendingYear(userId), null),
                DatePickerKeyboard.monthKeyboard(lang, friendWorkflowSessionService.getYearPageOffset(userId)));
    }

    private String datePrompt(Lang lang, String key, String name, Integer year, Integer month) {
        String base = Messages.get(lang, key, HtmlEscaper.escape(name));
        String breadcrumb = dateBreadcrumb(lang, year, month);
        if (breadcrumb == null) {
            return base;
        }
        return base + "\n📅 " + breadcrumb + " → __";
    }

    private String dateBreadcrumb(Lang lang, Integer year, Integer month) {
        if (month != null) {
            String monthLabel = Month.of(month).getDisplayName(TextStyle.FULL, lang.locale());
            monthLabel = monthLabel.substring(0, 1).toUpperCase(lang.locale()) + monthLabel.substring(1);
            return year != null ? monthLabel + " " + year : monthLabel;
        }
        if (year != null) {
            return String.valueOf(year);
        }
        return null;
    }

    public CallbackResult handleRelationship(String data, long userId, Lang lang) {
        return relationship(data.substring(RELATIONSHIP_PREFIX.length()), userId, lang, false);
    }

    private CallbackResult relationship(String value, long userId, Lang lang, boolean edit) {
        if (value.startsWith(RelationshipKeyboard.NAV) || "CUSTOM".equals(value)) {
            String name = friendWorkflowSessionService.getPendingName(userId);
            boolean missingTarget = edit ? friendWorkflowSessionService.getPendingId(userId) == null
                    : friendWorkflowSessionService.getPendingMonth(userId) == null || friendWorkflowSessionService.getPendingDay(userId) == null;
            if (name == null || missingTarget) return sessionExpired(lang);
            var expected = edit ? BotState.WAITING_FOR_EDIT_RELATIONSHIP : BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP;
            if (userStateService.getState(userId) != expected) return sessionExpired(lang);
            if ("CUSTOM".equals(value)) {
                userStateService.setState(userId, edit ? BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP
                        : BotState.WAITING_FOR_ADD_CUSTOM_RELATIONSHIP);
                return new CallbackResult(Messages.get(lang, "rel_custom_prompt"), FriendCards.back("CUSTOM_BACK", lang));
            }
            if (value.equals("NAV:HOME")) return relationshipHome(userId, lang, edit);
            return RelationshipKeyboard.navigate(lang, name, edit ? EDIT_REL_PREFIX : RELATIONSHIP_PREFIX, value);
        }
        Relationship selected;
        try {
            selected = "SKIP".equals(value) ? null : Relationship.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            return sessionExpired(lang);
        }
        return saveRelationship(userId, lang, edit, selected, null);
    }

    CallbackResult customRelationship(long userId, Lang lang, BotState state, String text) {
        if (!Friend.validCustomRelationship(text))
            return new CallbackResult(Messages.get(lang, "rel_custom_prompt"), FriendCards.back("CUSTOM_BACK", lang));
        return saveRelationship(userId, lang, state == BotState.WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP,
                Relationship.OTHER, text);
    }

    private CallbackResult saveRelationship(long userId, Lang lang, boolean edit, Relationship rel, String custom) {
        String name = friendWorkflowSessionService.getPendingName(userId);
        if (name == null) return sessionExpired(lang);
        if (edit) {
            String id = friendWorkflowSessionService.getPendingId(userId);
            if (id == null || !friendService.updateFriendRelationshipById(id, userId, rel, custom))
                return sessionExpired(lang);
            userStateService.clearState(userId);
            return new CallbackResult(Messages.get(lang, Messages.EDIT_REL_DONE, HtmlEscaper.escape(name)),
                    MessageBuilder.editAndListMarkup(lang));
        }
        Integer year = friendWorkflowSessionService.getPendingYear(userId);
        Integer month = friendWorkflowSessionService.getPendingMonth(userId);
        Integer day = friendWorkflowSessionService.getPendingDay(userId);
        if (month == null || day == null) return sessionExpired(lang);
        if (friendService.getFriends(userId).size() >= FriendService.FRIEND_CAP) {
            userStateService.clearState(userId);
            return new CallbackResult(Messages.get(lang, Messages.FRIEND_CAP, FriendService.FRIEND_CAP), null);
        }

        Friend added;
        try {
            added = new Friend(name, year, month, day, rel);
            if (custom != null) added.setCustomRelationship(custom);
            friendService.addBirthday(userId, added);
        } catch (IllegalArgumentException e) {
            userStateService.clearState(userId);
            String text = friendService.friendExists(userId, name)
                    ? Messages.get(lang, "duplicate_birthday")
                    : Messages.get(lang, Messages.SESSION_EXPIRED);
            return new CallbackResult(text, null);
        }

        userStateService.clearState(userId);
        return new CallbackResult(buildAddedPreview(lang, added),
                FriendCards.buttons(MessageBuilder.addAndListMarkup(lang), java.util.List.of(added), FriendCards.LIST));
    }

    public CallbackResult handleEditFieldRel(String data, long userId, Lang lang) {
        String id = data.substring(EditCallbackHandler.EDIT_FIELD_REL.length());
        Friend friend = friendService.findOwnedFriend(id, userId).orElse(null);
        if (friend == null) {
            return sessionExpired(lang);
        }

        friendWorkflowSessionService.setPendingName(userId, friend.getName());
        friendWorkflowSessionService.setPendingId(userId, id);
        userStateService.setState(userId, BotState.WAITING_FOR_EDIT_RELATIONSHIP);
        return RelationshipKeyboard.home(lang, friend.getName(), EDIT_REL_PREFIX, EditCallbackHandler.EDIT_PREFIX + id);
    }

    public CallbackResult handleEditRelationship(String data, long userId, Lang lang) {
        return relationship(data.substring(EDIT_REL_PREFIX.length()), userId, lang, true);
    }

    private Integer parseInteger(String raw, String logKey, String data) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            log.atDebug()
                    .setMessage(logKey)
                    .log();
            return null;
        }
    }

    private CallbackResult sessionExpired(Lang lang) {
        return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
    }

    private String buildAddedPreview(Lang lang, Friend friend) {
        StringJoiner text = new StringJoiner("\n");
        text.add(Messages.get(lang, Messages.FRIEND_ADDED_CARD));
        text.add("👤 " + HtmlEscaper.escape(friend.getName()));
        text.add("📅 " + formatBirthDate(lang, friend.getBirthYear(), friend.getBirthMonth(), friend.getBirthDay()));
        if (friend.getRelationship() != null) {
            String label = friend.relationshipLabel(lang);
            text.add("💞 " + HtmlEscaper.escape(label.substring(label.indexOf(' ') + 1)));
        }
        return text.toString();
    }

    private String formatBirthDate(Lang lang, Integer year, int month, int day) {
        String monthLabel = Month.of(month).getDisplayName(TextStyle.FULL, lang.locale());
        if (lang == Lang.EN) {
            monthLabel = monthLabel.substring(0, 1).toUpperCase(lang.locale()) + monthLabel.substring(1);
        }
        if (lang == Lang.EN) {
            return year != null ? monthLabel + " " + day + ", " + year : monthLabel + " " + day;
        }
        return year != null ? day + " " + monthLabel + " " + year : day + " " + monthLabel;
    }
}
