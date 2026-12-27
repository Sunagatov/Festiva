package com.festiva.command;

import com.festiva.bot.CallbackResult;
import com.festiva.command.handler.BulkAddCommandHandler;
import com.festiva.command.handler.MoreCommandHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.List;

import static com.festiva.command.handler.BirthdayView.button;
import static com.festiva.command.handler.MoreCommandHandler.*;

public final class Navigation {
    private Navigation() {}

    static String commandToken(String text) {
        return text.startsWith("/") ? text.split("[\\s@]", 2)[0] : "";
    }

    public static String entry(String text) {
        if (text == null) return null;
        String input = text.strip();
        String command = MessageBuilder.LABEL_TO_COMMAND.get(input);
        if (command == null && input.startsWith("/")) command = commandToken(input);
        if (command == null) return null;
        return switch (command) {
            case "/more" -> CALLBACK_BACK;
            case "/today" -> "TODAY_PAGE_0";
            case "/upcomingbirthdays" -> "UPCOMING_DAYS_30";
            case "/upcoming" -> "UP:30:all:0";
            case "/holidays" -> "H:home";
            case "/add" -> "NAV:add";
            default -> command.startsWith("NAV:") ? command : MoreCommandHandler.routeFor(command);
        };
    }

    public static InlineKeyboardRow row(Lang lang, String key, String action) {
        return new InlineKeyboardRow(button(Messages.get(lang, key), action));
    }

    public static InlineKeyboardRow back(Lang lang, String action) {
        return row(lang, Messages.MORE_BACK_BTN, action);
    }

    public static InlineKeyboardMarkup backMarkup(Lang lang, String action) {
        return InlineKeyboardMarkup.builder().keyboard(List.of(back(lang, action))).build();
    }

    private static CallbackResult screen(Lang lang, String key, InlineKeyboardRow... rows) {
        return new CallbackResult(Messages.get(lang, key),
                InlineKeyboardMarkup.builder().keyboard(List.of(rows)).build());
    }

    public static CallbackResult menu(String action, Lang lang) {
        return switch (action) {
            case "NAV:home" -> new CallbackResult("<b>Festiva</b>", MessageBuilder.inlineMenu(lang));
            case "NAV:add" -> screen(lang, "nav_add",
                    row(lang, "nav_birthday", "NAV:birthday"),
                    row(lang, "nav_personal", "H:types"),
                    row(lang, "nav_multiple", BulkAddCommandHandler.CALLBACK_PASTE),
                    row(lang, Messages.MORE_IMPORT_BTN, "NAV:import"), back(lang, "NAV:home"));
            case "NAV:events" -> screen(lang, "nav_events",
                    row(lang, "nav_birthdays", CALLBACK_BROWSE),
                    row(lang, "nav_calendar", "H:home"),
                    row(lang, "holiday_personal", "H:cat:personal:0"),
                    row(lang, Messages.MORE_JUBILEE_BTN, CALLBACK_JUBILEE),
                    row(lang, "nav_month", "NAV:month"),
                    row(lang, Messages.MORE_MISSED_BTN, CALLBACK_MISSED),
                    row(lang, "holiday_configure", "H:manage"), back(lang, "NAV:home"));
            case "NAV:import", "NAV:files" -> screen(lang, "nav_import",
                    row(lang, Messages.BULK_ADD_CSV_BTN, BulkAddCommandHandler.CALLBACK_CSV),
                    row(lang, Messages.BULK_ADD_ICS_BTN, BulkAddCommandHandler.CALLBACK_ICS),
                    back(lang, action.equals("NAV:files") ? "NAV:data" : "NAV:add"));
            case "NAV:alerts" -> screen(lang, "nav_alerts",
                    row(lang, "nav_birthdays", "FC:times:-:MORE_SETTINGS"),
                    row(lang, "nav_event_alerts", "H:manage"), back(lang, CALLBACK_SETTINGS));
            case "NAV:data" -> screen(lang, "nav_data",
                    row(lang, Messages.MORE_IMPORT_BTN, "NAV:files"),
                    row(lang, Messages.MORE_EXPORT_BTN, CALLBACK_EXPORT),
                    row(lang, "nav_delete", "NAV:delete"), back(lang, CALLBACK_SETTINGS));
            case "NAV:help" -> new CallbackResult(MessageBuilder.help(lang), backMarkup(lang, CALLBACK_BACK));
            default -> null;
        };
    }
}
