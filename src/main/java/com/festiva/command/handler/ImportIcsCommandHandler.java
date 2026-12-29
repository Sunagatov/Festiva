package com.festiva.command.handler;

import com.festiva.ai.IcsNameExtractorService;
import com.festiva.abuse.BotAbuseGuard;
import com.festiva.importing.IcsBirthdayParser;
import com.festiva.importing.IcsBirthdayParser.IcsEntry;
import com.festiva.importing.ImportFileReader;
import com.festiva.user.api.UserDateService;
import com.festiva.command.MessageBuilder;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.importing.PendingIcsImportService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.util.HtmlEscaper;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class ImportIcsCommandHandler implements StatefulCommandHandler {

    public static final String CALLBACK_ICS_CONFIRM = "ICS_CONFIRM";
    public static final String CALLBACK_ICS_CANCEL  = "ICS_CANCEL";

    private static final int PREVIEW_LIMIT = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final PendingIcsImportService pendingIcsImportService;
    private final ImportFileReader importFileReader;
    private final BotAbuseGuard abuseGuard;

    private final UserDateService userDateService;
    private final Optional<IcsNameExtractorService> icsNameExtractorService;

    @Override
    public String command() {
        return "/importics";
    }

    @Override
    public Set<BotState> handledStates() {
        return Set.of(BotState.WAITING_FOR_ICS_FILE);
    }

    @Override
    public SendMessage handle(Update update) {
        long userId = update.getMessage().getFrom().getId();
        long chatId = update.getMessage().getChatId();
        Lang lang = userPreferenceService.getLanguage(userId);
        userStateService.setState(userId, BotState.WAITING_FOR_ICS_FILE);
        return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_PROMPT), MessageBuilder.backToMoreMarkup(lang));
    }

    @Override
    public SendMessage handleState(Update update) {
        long userId = update.getMessage().getFrom().getId();
        long chatId = update.getMessage().getChatId();
        Lang lang = userPreferenceService.getLanguage(userId);

        if (!update.getMessage().hasDocument()) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_NOT_A_FILE), MessageBuilder.backToMoreMarkup(lang));
        }

        var doc = update.getMessage().getDocument();
        String mime = doc.getMimeType();
        if (mime != null && !mime.startsWith("text/") && !mime.equals("application/octet-stream")) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_WRONG_TYPE), MessageBuilder.backToMoreMarkup(lang));
        }
        if (doc.getFileSize() != null && doc.getFileSize() > ImportFileReader.MAX_BYTES) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_TOO_LARGE), MessageBuilder.backToMoreMarkup(lang));
        }

        if (!abuseGuard.allowImport(userId)) {
            return MessageBuilder.html(chatId, Messages.get(lang, "import_rate_limited"));
        }
        List<String> lines = downloadLines(doc.getFileId());
        if (lines == null) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_PARSE_ERROR), MessageBuilder.backToMoreMarkup(lang));
        }

        List<IcsEntry> entries;
        LocalDate today = userDateService.todayFor(userId);
        try {
            entries = IcsBirthdayParser.parse(lines, today);
        } catch (IllegalArgumentException ignored) {
            return MessageBuilder.html(chatId, Messages.get(lang, "ics_too_many_events"));
        }
        if (entries.isEmpty()) {
            userStateService.clearState(userId);
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_NO_EVENTS), MessageBuilder.backToMoreMarkup(lang));
        }

        List<Friend> current = friendService.getFriends(userId);
        Set<String> existing = current.stream()
                .map(friend -> Friend.normalizeName(friend.getName()))
                .collect(Collectors.toSet());
        if (current.size() >= FriendService.FRIEND_CAP) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.BULK_CAP_EXCEEDED, 0, FriendService.FRIEND_CAP));
        }

        List<Friend> candidates = new ArrayList<>();
        int invalidEntryCount = 0;
        int aiAttempts = 0;
        long enrichmentDeadline = System.nanoTime() + 5_000_000_000L;
        for (IcsEntry entry : entries) {
            try {
                candidates.add(convertToFriend(entry, aiAttempts++ < 10 && System.nanoTime() < enrichmentDeadline));
            } catch (IllegalArgumentException e) {
                invalidEntryCount++;
            }
        }

        List<Friend> toSave = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        if (invalidEntryCount > 0) {
            errors.add(Messages.get(lang, Messages.ICS_INVALID_SKIPPED, invalidEntryCount));
        }
        Set<String> seenInBatch = new java.util.HashSet<>();

        for (Friend friend : candidates) {
            String normalized = Friend.normalizeName(friend.getName());
            if (existing.contains(normalized)) {
                errors.add(Messages.get(lang, "ics_already_saved", HtmlEscaper.escape(friend.getName())));
            } else if (!seenInBatch.add(normalized)) {
                errors.add(Messages.get(lang, "ics_duplicate", HtmlEscaper.escape(friend.getName())));
            } else {
                toSave.add(friend);
            }
        }

        toSave = BulkAddCommandHandler.limitBatch(toSave, current.size(), errors, lang);
        if (toSave.isEmpty()) {
            userStateService.clearState(userId);
            String preview = buildPreviewLines(List.of(), errors, lang);
            return MessageBuilder.html(chatId,
                    Messages.get(lang, Messages.ICS_PREVIEW_NO_VALID, entries.size(), preview),
                    MessageBuilder.backToMoreMarkup(lang));
        }

        String previewId = pendingIcsImportService.save(userId, toSave);
        userStateService.setState(userId, BotState.WAITING_FOR_ICS_CONFIRM);

        String preview = buildPreviewLines(toSave, errors, lang);
        String text = Messages.get(lang, Messages.ICS_PREVIEW, entries.size(), preview, toSave.size());
        InlineKeyboardMarkup kb = InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.ICS_CONFIRM_BTN, toSave.size()))
                                .callbackData(CALLBACK_ICS_CONFIRM + ":" + previewId).build(),
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.ICS_CANCEL_BTN))
                                .callbackData(CALLBACK_ICS_CANCEL + ":" + previewId).build()
                ))).build();
        return MessageBuilder.html(chatId, text, kb);
    }

    private String resolveName(String summary) {
        try {
            return icsNameExtractorService.map(service -> service.extractName(summary))
                    .filter(name -> !name.isBlank()).map(Friend::sanitizeName).orElse(summary);
        } catch (RuntimeException failure) {
            log.warn("ics_ai_name_extraction_failed");
            return summary;
        }
    }

    private Friend convertToFriend(IcsEntry entry, boolean useAi) {
        String name = useAi ? resolveName(entry.summary()) : entry.summary();
        LocalDate date = entry.date();

        return new Friend(name, entry.yearTrusted() ? date.getYear() : null, date.getMonthValue(), date.getDayOfMonth());
    }

    private static String buildPreviewLines(List<Friend> valid, List<String> errors, Lang lang) {
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (Friend friend : valid.stream().limit(PREVIEW_LIMIT).toList()) {
            String dateStr = MessageBuilder.importDate(friend);
            sb.append("✅ ").append(HtmlEscaper.escape(friend.getName()))
                    .append(" — ").append(dateStr).append("\n");
            shown++;
        }
        for (String error : errors.stream().limit(Math.max(0, PREVIEW_LIMIT - shown)).toList()) {
            sb.append("❌ ").append(error).append("\n");
            shown++;
        }
        int hidden = valid.size() + errors.size() - shown;
        if (hidden > 0) {
            sb.append(Messages.get(lang, Messages.ITEMS_MORE, hidden)).append("\n");
        }
        return sb.toString().stripTrailing();
    }

    private List<String> downloadLines(String fileId) {
        try {
            return importFileReader.download(fileId);
        } catch (TelegramApiException | IOException e) {
            log.warn("ics_import_file_download_failed");
            return null;
        }
    }
}
