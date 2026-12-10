package com.festiva.command.handler;

import com.festiva.ai.IcsNameExtractorService;
import com.festiva.abuse.BotAbuseGuard;
import com.festiva.importing.ImportFileReader;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class ImportIcsCommandHandler implements StatefulCommandHandler {

    public static final String CALLBACK_ICS_CONFIRM = "ICS_CONFIRM";
    public static final String CALLBACK_ICS_CANCEL  = "ICS_CANCEL";

    private static final DateTimeFormatter ICS_DATE_FMT = new java.time.format.DateTimeFormatterBuilder()
            .appendPattern("yyyyMMdd").parseDefaulting(java.time.temporal.ChronoField.ERA, 1)
            .toFormatter(Locale.ROOT).withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final DateTimeFormatter CSV_DATE_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT);
    private static final int MAX_ICS_FILE_SIZE_BYTES = 512 * 1024;
    private static final int PREVIEW_LIMIT = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final PendingIcsImportService pendingIcsImportService;
    private final ImportFileReader importFileReader;
    private final BotAbuseGuard abuseGuard;

    @Autowired(required = false)
    private IcsNameExtractorService icsNameExtractorService;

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
        if (doc.getFileSize() != null && doc.getFileSize() > MAX_ICS_FILE_SIZE_BYTES) {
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
        try { entries = extractYearlyEntries(lines); }
        catch (IllegalArgumentException ignored) {
            return MessageBuilder.html(chatId, Messages.get(lang, "ics_too_many_events"));
        }
        if (entries.isEmpty()) {
            userStateService.clearState(userId);
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.ICS_NO_EVENTS), MessageBuilder.backToMoreMarkup(lang));
        }

        Set<String> existing = friendService.getFriends(userId).stream()
                .map(friend -> Friend.normalizeName(friend.getName()))
                .collect(Collectors.toSet());
        if (existing.size() >= FriendService.FRIEND_CAP) {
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
                errors.add(Messages.get(lang, Messages.BULK_ERROR_EXISTS, 0, HtmlEscaper.escape(friend.getName())));
            } else if (seenInBatch.contains(normalized)) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_DUPLICATE, 0, HtmlEscaper.escape(friend.getName())));
            } else if (friend.getName().length() > 100) {
                errors.add(Messages.get(lang, Messages.BULK_ERROR_NAME_LONG, 0));
            } else {
                seenInBatch.add(normalized);
                toSave.add(friend);
            }
        }

        int currentCount = existing.size();
        if (currentCount + toSave.size() > FriendService.FRIEND_CAP) {
            int allowed = Math.max(0, FriendService.FRIEND_CAP - currentCount);
            if (allowed < toSave.size()) {
                errors.add(Messages.get(lang, Messages.BULK_CAP_EXCEEDED, allowed, FriendService.FRIEND_CAP));
                toSave = toSave.subList(0, allowed);
            }
        }

        if (toSave.isEmpty()) {
            userStateService.clearState(userId);
            String preview = buildPreviewLines(List.of(), errors, lang);
            return MessageBuilder.html(chatId,
                    Messages.get(lang, Messages.ICS_PREVIEW_NO_VALID, entries.size(), preview),
                    MessageBuilder.backToMoreMarkup(lang));
        }

        pendingIcsImportService.save(userId, toSave);
        userStateService.setState(userId, BotState.WAITING_FOR_ICS_CONFIRM);

        String preview = buildPreviewLines(toSave, errors, lang);
        String text = Messages.get(lang, Messages.ICS_PREVIEW, entries.size(), preview, toSave.size());
        InlineKeyboardMarkup kb = InlineKeyboardMarkup.builder()
                .keyboard(List.of(new InlineKeyboardRow(
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.ICS_CONFIRM_BTN, toSave.size()))
                                .callbackData(CALLBACK_ICS_CONFIRM).build(),
                        InlineKeyboardButton.builder()
                                .text(Messages.get(lang, Messages.ICS_CANCEL_BTN))
                                .callbackData(CALLBACK_ICS_CANCEL).build()
                ))).build();
        return MessageBuilder.html(chatId, text, kb);
    }

    public record IcsEntry(String summary, LocalDate date, boolean yearTrusted) {}

    private static boolean isSummaryLine(String line) {
        return line.regionMatches(true, 0, "SUMMARY", 0, "SUMMARY".length())
                && line.length() > "SUMMARY".length()
                && (line.charAt("SUMMARY".length()) == ':' || line.charAt("SUMMARY".length()) == ';');
    }

    private static String valueAfterColon(String line) {
        int colon = line.indexOf(':');
        return colon >= 0 ? line.substring(colon + 1) : null;
    }

    private static boolean looksLikeBirthdaySummary(String summary) {
        if (summary == null) {
            return false;
        }
        String s = summary.toLowerCase(Locale.ROOT);
        return s.matches(".*\\b(birthday|bday|born|день рождения|др)\\b.*");
    }

    public static List<IcsEntry> extractYearlyEntries(List<String> raw) {
        List<String> unfolded = unfold(raw);
        List<IcsEntry> result = new ArrayList<>();
        String summary = null;
        String dtstart = null;
        boolean inEvent = false;
        boolean yearly = false;
        boolean isBirthday = false;
        boolean trustedYearSource = false;
        int eventCount = 0;

        for (String line : unfolded) {
            String upper = line.toUpperCase(Locale.ROOT);
            if (upper.equals("BEGIN:VEVENT")) {
                if (++eventCount > 1000) throw new IllegalArgumentException("Too many calendar events");
                inEvent = true;
                summary = null;
                dtstart = null;
                yearly = false;
                isBirthday = false;
                trustedYearSource = false;
            } else if (upper.equals("END:VEVENT")) {
                if (inEvent && dtstart != null && summary != null) {
                    boolean accept = isBirthday || (yearly && looksLikeBirthdaySummary(summary));

                    if (accept) {
                        LocalDate date = parseIcsDate(dtstart);
                        if (date != null) {
                            boolean yearTrusted = trustedYearSource && date.isBefore(LocalDate.now()) &&
                                    date.getYear() > 1900 &&
                                    date.getYear() < LocalDate.now().getYear();
                            if (result.size() >= FriendService.FRIEND_CAP) throw new IllegalArgumentException("Too many birthdays");
                            result.add(new IcsEntry(unescapeIcsText(summary.trim()), date, yearTrusted));
                        }
                    }
                }
                inEvent = false;
            } else if (inEvent) {
                if (isSummaryLine(line)) {
                    String value = valueAfterColon(line);
                    if (value != null) {
                        summary = value;
                    }
                } else if (upper.startsWith("DTSTART")) {
                    int colon = line.indexOf(':');
                    if (colon >= 0) {
                        dtstart = line.substring(colon + 1).trim();
                    }
                } else if (upper.startsWith("RRULE:") && upper.contains("FREQ=YEARLY")) {
                    yearly = true;
                } else if (upper.startsWith("X-GOOGLE-CALENDAR-CONTENT-TYPE:")
                        && line.toLowerCase(Locale.ROOT).contains("birthday")) {
                    isBirthday = true;
                    trustedYearSource = true;
                } else if (upper.startsWith("CATEGORIES:")
                        && line.toLowerCase(Locale.ROOT).contains("birthday")) {
                    isBirthday = true;
                } else if (upper.startsWith("BDAY:") || upper.startsWith("BDAY;")) {
                    dtstart = valueAfterColon(line);
                    isBirthday = true;
                    trustedYearSource = true;
                }
            }
        }
        return result;
    }

    public static List<String> extractYearlyCsvLines(List<String> raw) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT);
        return extractYearlyEntries(raw).stream()
                .map(entry -> entry.summary() + "," + entry.date().format(fmt))
                .toList();
    }

    private String resolveName(String summary) {
        if (icsNameExtractorService == null) {
            return summary == null ? null : summary.trim();
        }

        try {
            String extracted = icsNameExtractorService.extractName(summary);
            if (extracted == null || extracted.isBlank()) {
                return summary == null ? null : summary.trim();
            }
            return extracted.trim();
        } catch (Exception e) {
            log.atWarn()
                    .setMessage("ics_ai_name_extraction_failed")
                    .setCause(e)
                    .log();
            return summary == null ? null : summary.trim();
        }
    }

    private Friend convertToFriend(IcsEntry entry, boolean useAi) {
        String name = useAi ? resolveName(entry.summary()) : entry.summary();
        LocalDate date = entry.date();

        if (!entry.yearTrusted()) {
            return new Friend(name, null, date.getMonthValue(), date.getDayOfMonth());
        }

        return new Friend(name, date.getYear(), date.getMonthValue(), date.getDayOfMonth());
    }

    private static List<String> unfold(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            if (!line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t')) {
                if (!out.isEmpty()) {
                    if (out.getLast().length() + line.length() - 1 > ImportFileReader.MAX_LINE_CHARS) {
                        throw new IllegalArgumentException("Calendar logical line is too long");
                    }
                    out.set(out.size() - 1, out.getLast() + line.substring(1));
                }
            } else {
                out.add(line.replace("\r", ""));
            }
        }
        return out;
    }

    private static String unescapeIcsText(String value) {
        StringBuilder decoded = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()) {
                char escaped = value.charAt(++i);
                switch (escaped) {
                    case 'n', 'N' -> decoded.append(' ');
                    case '\\', ',', ';' -> decoded.append(escaped);
                    default -> decoded.append('\\').append(escaped);
                }
            } else {
                decoded.append(ch);
            }
        }
        return decoded.toString();
    }

    private static LocalDate parseIcsDate(String value) {
        String datePart = value.length() >= 8 ? value.substring(0, 8) : value;
        try {
            return LocalDate.parse(datePart, ICS_DATE_FMT);
        } catch (Exception e) {
            return null;
        }
    }

    private static String buildPreviewLines(List<Friend> valid, List<String> errors, Lang lang) {
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (Friend friend : valid.stream().limit(PREVIEW_LIMIT).toList()) {
            String dateStr = friend.hasYear()
                    ? friend.getBirthDate().format(CSV_DATE_FMT)
                    : String.format("%02d.%02d.", friend.getBirthMonthDay().getDayOfMonth(), friend.getBirthMonthDay().getMonthValue());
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
            log.atWarn()
                    .setMessage("ics_import_file_download_failed")
                    .addKeyValue("fileId", fileId)
                    .addKeyValue("exceptionType", e.getClass().getSimpleName())
                    .log();
            return null;
        }
    }
}
