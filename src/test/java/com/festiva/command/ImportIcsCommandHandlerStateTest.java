package com.festiva.command;

import com.festiva.command.handler.ImportIcsCommandHandler;
import com.festiva.ai.IcsNameExtractorService;
import com.festiva.user.api.UserDateService;
import java.time.LocalDate;
import java.util.Optional;
import com.festiva.abuse.BotAbuseGuard;
import com.festiva.importing.ImportFileReader;
import com.festiva.friend.api.FriendService;
import com.festiva.importing.PendingIcsImportService;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.Document;
import org.telegram.telegrambots.meta.api.objects.message.Message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("ImportIcsCommandHandler — state handling")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class ImportIcsCommandHandlerStateTest extends MessagesTestSupport {

    @Mock UserStateService userStateService;
    @Mock UserPreferenceService userPreferenceService;
    @Mock PendingIcsImportService pendingIcsImportService;
    @Mock ImportFileReader importFileReader;
    @Mock BotAbuseGuard abuseGuard;
    @Mock FriendService friendService;
    @Mock UserDateService dates;
    @Mock IcsNameExtractorService extractor;
    private ImportIcsCommandHandler handler;

    @BeforeEach
    void defaults() {
        lenient().when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.EN);
        lenient().when(abuseGuard.allowImport(anyLong())).thenReturn(true);
        lenient().when(dates.todayFor(1L)).thenReturn(LocalDate.of(2026, 1, 1));
        handler = new ImportIcsCommandHandler(
                friendService,
                userStateService,
                userPreferenceService,
                pendingIcsImportService,
                importFileReader,
                abuseGuard,
                dates,
                Optional.of(extractor)
        );
    }

    @Test
    @DisplayName("oversized ICS file is rejected at 512 KB")
    void oversizedFile_rejected() {
        Update update = documentUpdate(512L * 1024 + 1);

        var result = handler.handleState(update);

        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.ICS_TOO_LARGE));
        verify(userStateService, never()).clearState(anyLong());
    }

    @Test
    void oversizedCalendarIsRejectedBeforeAiAndFriendWrites() throws Exception {
        var lines = new java.util.ArrayList<String>();
        for (int i = 0; i < 1001; i++) lines.addAll(java.util.List.of("BEGIN:VEVENT", "END:VEVENT"));
        when(importFileReader.download("file-id")).thenReturn(lines);
        assertThat(handler.handleState(documentUpdate(100L)).getText()).contains("Calendar is too large");
        org.mockito.Mockito.verifyNoInteractions(extractor, friendService, pendingIcsImportService);
        verify(userStateService, never()).clearState(anyLong());
    }

    @Test
    void validCalendarLimitsAiAndRetainsRemainingOriginalNames() throws Exception {
        when(extractor.extractName(org.mockito.ArgumentMatchers.anyString())).thenAnswer(i -> i.getArgument(0));
        var lines = new java.util.ArrayList<String>();
        for (int i = 0; i < 15; i++) lines.addAll(java.util.List.of("BEGIN:VEVENT", "SUMMARY:Birthday of Name" + i,
                "DTSTART;VALUE=DATE:19900101", "RRULE:FREQ=YEARLY", "END:VEVENT"));
        when(importFileReader.download("file-id")).thenReturn(lines);
        when(pendingIcsImportService.save(anyLong(), org.mockito.ArgumentMatchers.anyList())).thenReturn("current");
        var result = handler.handleState(documentUpdate(100L));
        assertThat(result.getText()).contains("15");
        var keyboard = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(keyboard.getKeyboard().getFirst()).extracting(button -> button.getCallbackData())
                .containsExactly("ICS_CONFIRM:current", "ICS_CANCEL:current");
        verify(extractor, org.mockito.Mockito.times(10)).extractName(org.mockito.ArgumentMatchers.anyString());
        org.mockito.ArgumentCaptor<java.util.List<com.festiva.friend.entity.Friend>> captured = org.mockito.ArgumentCaptor.captor();
        verify(pendingIcsImportService).save(org.mockito.ArgumentMatchers.eq(1L), captured.capture());
        assertThat(captured.getValue()).hasSize(15);
        assertThat(captured.getValue().getLast().getName()).isEqualTo("Birthday of Name14");
    }

    @Test
    void namesakesCountTowardCapacityBeforeEnrichment() throws Exception {
        when(importFileReader.download("file-id")).thenReturn(java.util.List.of("BEGIN:VEVENT", "SUMMARY:Birthday of Fixture",
                "DTSTART;VALUE=DATE:19900101", "RRULE:FREQ=YEARLY", "END:VEVENT"));
        when(friendService.getFriends(1L)).thenReturn(java.util.stream.IntStream.range(0, FriendService.FRIEND_CAP)
                .mapToObj(i -> new com.festiva.friend.entity.Friend("Same", 1900 + i, 1, 1)).toList());
        assertThat(handler.handleState(documentUpdate(100L)).getText())
                .contains(Messages.get(Lang.EN, Messages.BULK_CAP_EXCEEDED, 0, FriendService.FRIEND_CAP));
        org.mockito.Mockito.verifyNoInteractions(extractor, pendingIcsImportService);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void previewUsesLocalYearAndReportsInvalidAndDuplicateEntriesWithoutLineZero(Lang lang) throws Exception {
        when(userPreferenceService.getLanguage(1L)).thenReturn(lang);
        when(dates.todayFor(1L)).thenReturn(LocalDate.of(2025, 12, 31));
        when(importFileReader.download("file-id")).thenReturn(java.util.List.of(
                "BEGIN:VEVENT", "SUMMARY:Fixture", "BDAY:20250101", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Fixture", "BDAY:20250101", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:" + "x".repeat(101), "BDAY:19800301", "END:VEVENT"));
        when(pendingIcsImportService.save(anyLong(), org.mockito.ArgumentMatchers.anyList())).thenReturn("preview");
        var text = handler.handleState(documentUpdate(300L)).getText();
        assertThat(text).contains("01.01.", lang == Lang.EN ? "skipped: 1" : "записей: 1",
                        lang == Lang.EN ? "more than once" : "несколько раз")
                .doesNotContain("2025", "{0}", "Line 0", "Строка 0");
    }

    private Update documentUpdate(Long size) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);

        Document document = mock(Document.class);
        when(document.getMimeType()).thenReturn("text/calendar");
        when(document.getFileSize()).thenReturn(size);
        lenient().when(document.getFileId()).thenReturn("file-id");

        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(1L);
        when(message.hasDocument()).thenReturn(true);
        when(message.getDocument()).thenReturn(document);

        Update update = mock(Update.class);
        when(update.getMessage()).thenReturn(message);
        return update;
    }

    @Test
    void invalidEnrichmentKeepsTheOriginalValidBirthday() throws Exception {
        when(importFileReader.download("file-id")).thenReturn(java.util.List.of(
                "BEGIN:VEVENT", "SUMMARY:Original", "BDAY:20000101", "END:VEVENT"));
        when(extractor.extractName("Original")).thenReturn("x".repeat(101));
        when(pendingIcsImportService.save(anyLong(), org.mockito.ArgumentMatchers.anyList())).thenReturn("current");

        assertThat(handler.handleState(documentUpdate(100L)).getText()).contains("Original");
        verify(pendingIcsImportService).save(org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.argThat(batch -> batch.size() == 1
                        && batch.getFirst().getName().equals("Original")));
    }
}
