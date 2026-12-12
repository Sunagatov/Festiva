package com.festiva.friend.api;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.command.handler.BirthdayView;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.DatePickerCallbackHandler;
import com.festiva.friend.handler.DatePickerKeyboard;
import com.festiva.friend.handler.EditCallbackHandler;
import com.festiva.friend.handler.EditFriendCommandHandler;
import com.festiva.friend.handler.FriendCards;
import com.festiva.friend.handler.ListCommandHandler;
import com.festiva.friend.handler.RemoveCommandHandler;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class FriendCallbackService {

    private static final String MONTH_PREFIX = "MONTH_";
    private static final String REMOVE_PREFIX = "REMOVE_";
    private static final String CONFIRM_PREFIX = "CONFIRM_REMOVE_";
    private static final String CANCEL_REMOVE = "CANCEL_REMOVE";
    private static final String CURRENT_MONTH = "CURRENT";
    private static final String LIST_SORT_DATE = "LIST_SORT_DATE";
    private static final String LIST_SORT_NAME = "LIST_SORT_NAME";
    private static final int PAGE_SIZE = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final DatePickerCallbackHandler datePickerHandler;
    private final EditCallbackHandler editHandler;
    private final RemoveCommandHandler removeCommandHandler;
    private final EditFriendCommandHandler editFriendCommandHandler;
    private final FriendWorkflowSessionService friendWorkflowSessionService;
    private final UserDateService userDateService;
    private final ListCommandHandler listHandler;

    public CallbackResult handle(String data, long userId, Lang lang) {
        CallbackResult result;
        if ((result = dispatchDatePicker(data, userId, lang)) != null) {
            return result;
        }
        if ((result = dispatchEdit(data, userId, lang)) != null) {
            return result;
        }
        if ((result = dispatchRemove(data, userId, lang)) != null) {
            return result;
        }
        if ((result = dispatchList(data, userId, lang)) != null) {
            return result;
        }
        if (data.startsWith(MONTH_PREFIX)) {
            return handleMonth(userId, data, lang);
        }
        return null;
    }

    private CallbackResult dispatchDatePicker(String data, long userId, Lang lang) {
        if (data.startsWith(DatePickerCallbackHandler.RELATIONSHIP_PREFIX)
                && userStateService.getState(userId) != BotState.WAITING_FOR_ADD_FRIEND_RELATIONSHIP)
            return sessionExpired(lang);
        if (data.startsWith(DatePickerCallbackHandler.EDIT_REL_PREFIX)
                && userStateService.getState(userId) != BotState.WAITING_FOR_EDIT_RELATIONSHIP)
            return sessionExpired(lang);
        if (data.startsWith("DATE_")) {
            BotState state = userStateService.getState(userId);
            if (state != BotState.WAITING_FOR_ADD_FRIEND_DATE && state != BotState.WAITING_FOR_EDIT_DATE)
                return sessionExpired(lang);
        }
        if (data.startsWith(DatePickerKeyboard.DATE_YEAR_PAGE_PREFIX)) {
            return datePickerHandler.handleYearPage(data, userId, lang);
        }
        if (data.startsWith(DatePickerKeyboard.DATE_YEAR_PREFIX)) {
            return datePickerHandler.handleYearPick(data, userId, lang);
        }
        if (DatePickerKeyboard.DATE_SKIP_YEAR.equals(data)) {
            return datePickerHandler.handleSkipYear(userId, lang);
        }
        if (data.startsWith(DatePickerKeyboard.DATE_MONTH_PREFIX)) {
            return datePickerHandler.handleMonthPick(data, userId, lang);
        }
        if (data.startsWith(DatePickerKeyboard.DATE_DAY_PREFIX)) {
            return datePickerHandler.handleDayPick(data, userId, lang);
        }
        if (data.startsWith(DatePickerKeyboard.DATE_BACK_TO_YEAR)) {
            return datePickerHandler.handleBackToYear(data, userId, lang);
        }
        if (DatePickerKeyboard.DATE_BACK_TO_MONTH.equals(data)) {
            return datePickerHandler.handleBackToMonth(userId, lang);
        }
        if (data.startsWith(DatePickerCallbackHandler.RELATIONSHIP_PREFIX)) {
            return datePickerHandler.handleRelationship(data, userId, lang);
        }
        if (data.startsWith(DatePickerCallbackHandler.EDIT_REL_PREFIX)) {
            return datePickerHandler.handleEditRelationship(data, userId, lang);
        }
        return null;
    }

    private CallbackResult dispatchEdit(String data, long userId, Lang lang) {
        if (data.startsWith(EditFriendCommandHandler.EDIT_PAGE_PREFIX)) {
            return handleEditPage(data, userId, lang);
        }
        if (data.startsWith(EditCallbackHandler.EDIT_FIELD_NOTIFY)) {
            return editHandler.handleEditNotify(data, userId, lang);
        }
        if (data.startsWith(EditCallbackHandler.EDIT_FIELD_NAME)) {
            return editHandler.handleEditFieldName(data, userId, lang);
        }
        if (data.startsWith(EditCallbackHandler.EDIT_FIELD_DATE)) {
            return editHandler.handleEditFieldDate(data, userId, lang);
        }
        if (data.startsWith(EditCallbackHandler.EDIT_FIELD_REL)) {
            return datePickerHandler.handleEditFieldRel(data, userId, lang);
        }
        if (data.startsWith(EditCallbackHandler.EDIT_PREFIX)) {
            return editHandler.handleEditSelect(data, userId, lang);
        }
        return null;
    }

    private CallbackResult dispatchRemove(String data, long userId, Lang lang) {
        if (data.startsWith(RemoveCommandHandler.REMOVE_PAGE_PREFIX)) {
            return handleRemovePage(data, userId, lang);
        }
        if (data.startsWith(CONFIRM_PREFIX)) {
            return handleConfirmRemove(userId, data.substring(CONFIRM_PREFIX.length()), lang);
        }
        if (data.startsWith(REMOVE_PREFIX)) {
            return handleRemove(data, userId, lang);
        }
        if (CANCEL_REMOVE.equals(data)) {
            return handleCancelRemove(userId, lang);
        }
        return null;
    }

    private CallbackResult dispatchList(String data, long userId, Lang lang) {
        if (data.startsWith(ListCommandHandler.LIST_PAGE_PREFIX)) {
            userStateService.clearState(userId);
            return handleListPage(data, userId, lang);
        }
        if (data.startsWith(LIST_SORT_DATE) || data.startsWith(LIST_SORT_NAME)) {
            userStateService.clearState(userId);
            return handleListSort(data, userId, lang);
        }
        return null;
    }

    private CallbackResult handleListSort(String data, long userId, Lang lang) {
        boolean byDate = data.startsWith(LIST_SORT_DATE);
        Integer page = parsePageSuffix(data);
        if (page == null) {
            return sessionExpired(lang);
        }

        var friends = friendService.getFriendsSortedByDayMonth(userId);
        return new CallbackResult(listHandler.buildText(friends, lang, byDate, page, userId),
                listHandler.pageKeyboard(lang, byDate, page, friends, 0));
    }

    private CallbackResult handleListPage(String data, long userId, Lang lang) {
        String suffix = data.substring(ListCommandHandler.LIST_PAGE_PREFIX.length());
        boolean byDate;
        if (suffix.startsWith("DATE_")) {
            byDate = true;
        } else if (suffix.startsWith("NAME_")) {
            byDate = false;
        } else {
            log.atDebug()
                    .setMessage("callback_list_page_mode_invalid")
                    .log();
            return sessionExpired(lang);
        }

        Integer page = parsePageSuffix(data);
        if (page == null) {
            return sessionExpired(lang);
        }

        var friends = friendService.getFriendsSortedByDayMonth(userId);
        return new CallbackResult(listHandler.buildText(friends, lang, byDate, page, userId),
                listHandler.pageKeyboard(lang, byDate, page, friends, 0));
    }

    private Integer parsePageSuffix(String data) {
        int idx = data.lastIndexOf('_');
        if (idx < 0) {
            log.atDebug()
                    .setMessage("callback_page_parse_failed")
                    .addKeyValue("reason", "missing_suffix")
                    .log();
            return null;
        }

        try {
            int page = Integer.parseInt(data.substring(idx + 1));
            if (page < 0) {
                log.atDebug()
                        .setMessage("callback_page_parse_failed")
                        .addKeyValue("reason", "negative_page")
                        .log();
                return null;
            }
            return page;
        } catch (NumberFormatException e) {
            log.atDebug()
                    .setMessage("callback_page_parse_failed")
                    .addKeyValue("reason", "number_format")
                    .log();
            return null;
        }
    }

    private CallbackResult handleRemovePage(String data, long userId, Lang lang) {
        String rawPage = data.substring(RemoveCommandHandler.REMOVE_PAGE_PREFIX.length());
        try {
            int page = Integer.parseInt(rawPage);
            if (page < 0) {
                return sessionExpired(lang);
            }

            var friends = friendService.getFriendsSortedByDayMonth(userId);
            if (friends.isEmpty()) {
                return new CallbackResult(Messages.get(lang, Messages.FRIENDS_EMPTY), MessageBuilder.emptyStateAddMarkup(lang));
            }
            return new CallbackResult(Messages.get(lang, Messages.SELECT_REMOVE),
                    removeCommandHandler.keyboard(friends, page, lang));
        } catch (NumberFormatException e) {
            log.atDebug()
                    .setMessage("callback_remove_page_parse_failed")
                    .log();
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleEditPage(String data, long userId, Lang lang) {
        String rawPage = data.substring(EditFriendCommandHandler.EDIT_PAGE_PREFIX.length());
        try {
            int page = Integer.parseInt(rawPage);
            if (page < 0) {
                return sessionExpired(lang);
            }

            var friends = friendService.getFriendsSortedByDayMonth(userId);
            if (friends.isEmpty()) {
                return new CallbackResult(Messages.get(lang, Messages.FRIENDS_EMPTY), MessageBuilder.emptyStateAddMarkup(lang));
            }
            return new CallbackResult(Messages.get(lang, Messages.EDIT_SELECT),
                    editFriendCommandHandler.keyboard(friends, page, lang));
        } catch (NumberFormatException e) {
            log.atDebug()
                    .setMessage("callback_edit_page_parse_failed")
                    .log();
            return sessionExpired(lang);
        }
    }

    private CallbackResult handleRemove(String data, long userId, Lang lang) {
        String id = data.substring(REMOVE_PREFIX.length());
        Friend friend = friendService.findOwnedFriend(id, userId).orElse(null);
        if (friend == null) {
            return sessionExpired(lang);
        }

        String name = friend.getName();
        friendWorkflowSessionService.setPendingName(userId, name);
        friendWorkflowSessionService.setPendingId(userId, id);
        userStateService.setState(userId, BotState.WAITING_FOR_REMOVE_CONFIRM);
        return new CallbackResult(Messages.get(lang, Messages.CONFIRM_REMOVE_ASK, HtmlEscaper.escape(name)) + "\n" + formatMonthCardDate(friend, lang), confirmKeyboard(id, lang));
    }

    private CallbackResult handleConfirmRemove(long userId, String id, Lang lang) {
        Friend friend = friendService.findOwnedFriend(id, userId).orElse(null);
        if (friend == null) {
            return sessionExpired(lang);
        }

        String name = friend.getName();
        friendService.deleteFriendById(id, userId);
        userStateService.clearState(userId);
        return new CallbackResult(Messages.get(lang, Messages.FRIEND_REMOVED, HtmlEscaper.escape(name)), MessageBuilder.addAndListMarkup(lang));
    }

    private CallbackResult handleCancelRemove(long userId, Lang lang) {
        userStateService.clearState(userId);
        return new CallbackResult(Messages.get(lang, Messages.CONFIRM_REMOVE_CANCEL), MessageBuilder.listButtonMarkup(lang));
    }

    private CallbackResult handleMonth(long userId, String data, Lang lang) {
        userStateService.clearState(userId);
        String value = data.substring(MONTH_PREFIX.length());
        int requestedPage = 0;
        int pageSeparator = value.lastIndexOf("_PAGE_");
        if (pageSeparator >= 0) {
            try {
                requestedPage = Integer.parseInt(value.substring(pageSeparator + "_PAGE_".length()));
                value = value.substring(0, pageSeparator);
            } catch (NumberFormatException e) {
                return new CallbackResult(Messages.get(lang, Messages.MONTH_PARSE_ERROR), null);
            }
        }
        int month;
        if (CURRENT_MONTH.equalsIgnoreCase(value)) {
            month = userDateService.todayFor(userId).getMonthValue();
        } else {
            try {
                month = Integer.parseInt(value);
            } catch (NumberFormatException e) {
                log.atDebug()
                        .setMessage("callback_month_parse_failed")
                        .log();
                return new CallbackResult(Messages.get(lang, Messages.MONTH_PARSE_ERROR), null);
            }
        }

        if (month < 1 || month > 12) {
            log.atDebug()
                    .setMessage("callback_month_invalid")
                    .log();
            return new CallbackResult(Messages.get(lang, Messages.MONTH_PARSE_ERROR), null);
        }

        var filtered = friendService.getFriendsSortedByDayMonth(userId).stream()
                .filter(f -> f.getBirthMonthDay().getMonthValue() == month)
                .toList();

        LocalDate today = userDateService.todayFor(userId);
        var monthView = new BirthdayView(BirthdayView.Screen.MONTH, java.time.YearMonth.of(today.getYear(), month).toString(),
                Math.clamp(requestedPage, 0, 99), 0);
        return monthResults(filtered, lang, today, monthView);
    }

    public static CallbackResult monthResults(List<Friend> filtered, Lang lang, LocalDate today, BirthdayView view) {
        int month = java.time.YearMonth.parse(view.value()).getMonthValue();
        String raw = Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, lang.locale());
        String monthName = Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
        int totalPages = Math.ceilDiv(filtered.size(), PAGE_SIZE);
        int page = Math.max(0, Math.min(view.page(), totalPages - 1));
        var current = view.move(view.value(), page);
        var controls = new java.util.ArrayList<>(MessageBuilder.browseMarkup(lang).getKeyboard());
        controls.add(1, new InlineKeyboardRow(current.filters(lang)));
        var browse = InlineKeyboardMarkup.builder().keyboard(controls).build();
        if (filtered.isEmpty()) {
            return new CallbackResult(Messages.get(lang, Messages.BIRTHDAYS_NONE, monthName), browse);
        }

        int from = page * PAGE_SIZE;
        List<Friend> pageFriends = filtered.subList(from, Math.min(from + PAGE_SIZE, filtered.size()));
        StringBuilder sb = new StringBuilder(Messages.get(lang, Messages.BIRTHDAYS_HEADER, monthName) + "\n\n");
        pageFriends.forEach(f -> {
            long days = java.time.temporal.ChronoUnit.DAYS.between(today, f.nextBirthday(today));
            LocalDate next = f.nextBirthday(today);
            boolean alreadyCelebrated = next.equals(today) || next.getYear() > today.getYear();

            sb.append(days == 0 ? "🎂 " : "")
                    .append("<b>").append(com.festiva.util.HtmlEscaper.escape(f.getName())).append("</b>");
            if (f.getRelationship() != null) {
                String label = f.getRelationship().label(lang);
                int firstSpace = label.indexOf(' ');
                sb.append(" ").append(label);
            }
            sb.append("\n");

            List<String> detail = new java.util.ArrayList<>();
            detail.add(formatMonthCardDate(f, lang));
            detail.add(f.getZodiac());
            if (f.hasYear() && alreadyCelebrated) {
                detail.add(Messages.yearsRu(lang, f.getAge(today)));
            }
            sb.append("↳ ").append(String.join(" ", detail)).append("\n");

            List<String> status = new java.util.ArrayList<>();
            if (!alreadyCelebrated) {
                status.add(Messages.get(lang, Messages.LIST_DAYS_LEFT, days));
                if (f.hasYear()) {
                    status.add(Messages.get(lang, Messages.LIST_WILL_TURN, Messages.yearsRu(lang, f.getNextAge(today))));
                }
            } else if (days == 0) {
                status.add(Messages.get(lang, Messages.LIST_DAYS_TODAY));
            }
            if (!status.isEmpty()) {
                sb.append("  ").append(String.join(" ", status)).append("\n");
            }
            sb.append("\n");
        });
        if (totalPages > 1) {
            sb.append(Messages.get(lang, Messages.LIST_PAGE, page + 1, totalPages)).append("\n");
        }
        InlineKeyboardMarkup markup = current.paginate(browse, MONTH_PREFIX + month + "_PAGE_", totalPages);
        return new CallbackResult(sb.toString(), FriendCards.buttons(markup, pageFriends, current.data()));
    }

    private static String formatMonthCardDate(Friend friend, Lang lang) {
        int month = friend.getBirthMonthDay().getMonthValue();
        String rawMonth = Month.of(month).getDisplayName(TextStyle.SHORT, lang.locale());
        String normalizedMonth = rawMonth.replace(".", "");
        String trimmedMonth = normalizedMonth.length() > 3 ? normalizedMonth.substring(0, 3) : normalizedMonth;
        String shortMonth = Character.toUpperCase(trimmedMonth.charAt(0)) + trimmedMonth.substring(1);
        if (friend.hasYear()) {
            return friend.getBirthMonthDay().getDayOfMonth() + " " + shortMonth + " " + friend.getBirthYear();
        }
        return friend.getBirthMonthDay().getDayOfMonth() + " " + shortMonth;
    }

    private InlineKeyboardMarkup confirmKeyboard(String id, Lang lang) {
        return InlineKeyboardMarkup.builder().keyboard(List.of(new InlineKeyboardRow(
                InlineKeyboardButton.builder().text(Messages.get(lang, Messages.CONFIRM_YES)).callbackData(CONFIRM_PREFIX + id).build(),
                InlineKeyboardButton.builder().text(Messages.get(lang, Messages.CONFIRM_NO)).callbackData(CANCEL_REMOVE).build()
        ))).build();
    }

    private CallbackResult sessionExpired(Lang lang) {
        return new CallbackResult(Messages.get(lang, Messages.SESSION_EXPIRED), null);
    }
}
