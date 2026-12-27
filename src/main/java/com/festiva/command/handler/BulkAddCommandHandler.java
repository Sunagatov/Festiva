package com.festiva.command.handler;

import com.festiva.command.Navigation;
import com.festiva.command.MessageBuilder;
import com.festiva.abuse.BotAbuseGuard;
import com.festiva.importing.ImportFileReader;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.validation.BulkAddParser;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.util.HtmlEscaper;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.InputFile;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class BulkAddCommandHandler implements StatefulCommandHandler {

    public static final String CALLBACK_PASTE = "BULK_PASTE";
    public static final String CALLBACK_CSV   = "BULK_CSV";
    public static final String CALLBACK_ICS   = "BULK_ICS";

    private static final int DISPLAY_ERROR_LIMIT = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final TelegramClient telegramClient;
    private final UserPreferenceService userPreferenceService;
    private final UserDateService userDateService;
    private final ImportFileReader importFileReader;
    private final BotAbuseGuard abuseGuard;

    @Override
    public String command() {
        return "/addmany";
    }

    @Override
    public Set<BotState> handledStates() {
        return Set.of(BotState.WAITING_FOR_BULK_ADD);
    }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        userStateService.setState(userId, BotState.WAITING_FOR_BULK_ADD);

        InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.builder()
                .keyboard(List.of(
                        new InlineKeyboardRow(
                                InlineKeyboardButton.builder().text(Messages.get(lang, Messages.BULK_ADD_PASTE_BTN)).callbackData(CALLBACK_PASTE).build(),
                                InlineKeyboardButton.builder().text(Messages.get(lang, Messages.BULK_ADD_CSV_BTN)).callbackData(CALLBACK_CSV).build()
                        ),
                        new InlineKeyboardRow(
                                InlineKeyboardButton.builder().text(Messages.get(lang, Messages.BULK_ADD_ICS_BTN)).callbackData(CALLBACK_ICS).build()
                        ),
                        MessageBuilder.backToMoreRow(lang)
                )).build();

        return MessageBuilder.html(chatId, Messages.get(lang, Messages.BULK_ADD_CHOOSE), keyboard);
    }

    public void sendCsvTemplate(long chatId, Lang lang) {
        try {
            String csv = "name,birthday,relationship\nAlice,15.03.1990,friend\nBob,22.07.1985,\n";
            InputFile file = new InputFile(
                    new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                    "friends_template.csv");
            telegramClient.execute(SendDocument.builder()
                    .chatId(chatId)
                    .document(file)
                    .caption(Messages.get(lang, Messages.BULK_ADD_CSV_CAPTION))
                    .build());
        } catch (TelegramApiException | RuntimeException e) {
            log.warn("bulk_add_template_send_failed");
        }
    }

    public SendMessage promptPaste(long chatId, long userId, Lang lang) {
        userStateService.setState(userId, BotState.WAITING_FOR_BULK_ADD);
        return MessageBuilder.html(chatId, Messages.get(lang, Messages.BULK_ADD_PROMPT), Navigation.backMarkup(lang, "NAV:add"));
    }

    @Override
    public SendMessage handleState(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);

        List<String> lines;

        if (!abuseGuard.allowImport(userId)) {
            return MessageBuilder.html(chatId, Messages.get(lang, "import_rate_limited"));
        }

        if (update.getMessage().hasDocument()) {
            lines = downloadDocument(update);
            if (lines == null) {
                return MessageBuilder.html(chatId, Messages.get(lang, Messages.BULK_ADD_FILE_INVALID));
            }
        } else if (update.getMessage().hasText()) {
            lines = Arrays.asList(update.getMessage().getText().split("\n"));
        } else {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.BULK_ADD_FILE_INVALID));
        }

        List<Friend> current = friendService.getFriends(userId);
        Set<String> existing = current.stream()
                .map(friend -> Friend.normalizeName(friend.getName()))
                .collect(Collectors.toSet());

        BulkAddParser.ParseResult result = BulkAddParser.parse(lines, existing, lang, userDateService.todayFor(userId));

        if (result.noData()) {
            return MessageBuilder.html(chatId, result.errors().getFirst());
        }

        List<String> errors = new ArrayList<>(result.errors());

        List<Friend> toAdd = limitBatch(result.valid(), current.size(), errors, lang);

        var batch = friendService.importFriends(userId, toAdd);
        for (String duplicate : batch.duplicates()) {
            errors.add(Messages.get(lang, Messages.NAME_EXISTS, HtmlEscaper.escape(duplicate)));
        }
        if (batch.invalid() > 0) {
            errors.add(Messages.get(lang, Messages.ICS_INVALID_SKIPPED, batch.invalid()));
        }
        if (batch.overCapacity() > 0) {
            errors.add(Messages.get(lang, Messages.BULK_CAP_EXCEEDED, 0, FriendService.FRIEND_CAP));
        }

        userStateService.clearState(userId);

        log.atInfo()
                .setMessage("bulk_add_completed")
                .addKeyValue("submittedCount", lines.size())
                .addKeyValue("parsedCount", result.valid().size())
                .addKeyValue("addedCount", batch.saved())
                .addKeyValue("rejectedCount", batch.duplicates().size() + batch.invalid() + batch.overCapacity())
                .addKeyValue("failureCount", batch.unconfirmed())
                .addKeyValue("errorCount", errors.size())
                .log();

        if (batch.unconfirmed() > 0) log.warn("bulk_import_save_failed");
        String response = buildResponse(lang, batch, errors);
        return batch.saved() == 0 ? MessageBuilder.html(chatId, response)
                : MessageBuilder.html(chatId, response, MessageBuilder.coffeeMarkup(lang));
    }

    static List<Friend> limitBatch(List<Friend> candidates, int currentCount, List<String> errors, Lang lang) {
        int available = Math.max(0, FriendService.FRIEND_CAP - currentCount);
        if (candidates.size() <= available) return candidates;
        errors.add(Messages.get(lang, Messages.BULK_CAP_EXCEEDED, available, FriendService.FRIEND_CAP));
        return candidates.subList(0, available);
    }

    private String buildResponse(Lang lang, FriendService.ImportResult batch, List<String> errors) {
        StringBuilder sb = new StringBuilder();
        if (batch.saved() > 0) {
            sb.append(Messages.get(lang, Messages.BULK_ADD_SUCCESS, batch.saved()))
                    .append("\n")
                    .append(Messages.get(lang, Messages.BULK_ADD_SUCCESS_HINT));
        }
        if (batch.unconfirmed() > 0) {
            if (!sb.isEmpty()) sb.append("\n");
            sb.append(Messages.get(lang, "import_unconfirmed", batch.unconfirmed()));
        }
        if (!errors.isEmpty()) {
            String errorList = errors.stream()
                    .limit(DISPLAY_ERROR_LIMIT)
                    .map(e -> "• " + e)
                    .collect(Collectors.joining("\n"));
            int hiddenErrors = errors.size() - Math.min(errors.size(), DISPLAY_ERROR_LIMIT);
            if (hiddenErrors > 0) {
                errorList += "\n" + Messages.get(lang, Messages.ITEMS_MORE, hiddenErrors);
            }
            if (!sb.isEmpty()) {
                sb.append("\n\n");
            }
            sb.append(Messages.get(lang, Messages.BULK_ADD_ERRORS, errors.size(), errorList))
                    .append("\n")
                    .append(Messages.get(lang, Messages.BULK_ADD_RETRY_HINT));
        }
        if (sb.isEmpty()) {
            sb.append(Messages.get(lang, Messages.BULK_ADD_EMPTY));
        }
        return sb.toString();
    }

    private List<String> downloadDocument(Update update) {
        try {
            var doc = update.getMessage().getDocument();
            String mime = doc.getMimeType();
            if (mime != null && !mime.startsWith("text/") && !mime.equals("application/octet-stream")) {
                return null;
            }
            if (doc.getFileSize() != null && doc.getFileSize() > ImportFileReader.MAX_BYTES) {
                return null;
            }

            return importFileReader.download(doc.getFileId());
        } catch (TelegramApiException | IOException e) {
            log.warn("bulk_add_file_download_failed");
            return null;
        }
    }
}
