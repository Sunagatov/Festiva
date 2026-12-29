package com.festiva.command;

import com.festiva.abuse.BotAbuseGuard;
import com.festiva.command.handler.BulkAddCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.importing.ImportFileReader;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("BulkAddCommandHandler")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class BulkAddCommandHandlerTest extends MessagesTestSupport {

    private final FriendMongoRepository repository = mock(FriendMongoRepository.class);
    @Spy private FriendService friendService = new FriendService(repository, mock(org.springframework.data.mongodb.core.MongoTemplate.class));
    @Mock UserStateService userStateService;
    @Mock TelegramClient telegramClient;
    @Mock UserPreferenceService userPreferenceService;
    @Mock UserDateService userDateService;
    @Mock ImportFileReader importFileReader;
    @Mock BotAbuseGuard abuseGuard;
    @InjectMocks BulkAddCommandHandler handler;

    @Test
    void deniedImportPreservesStateAndSkipsFileAndDatabaseWork() {
        when(abuseGuard.allowImport(1L)).thenReturn(false);
        assertThat(handler.handleState(update("Alice,15.03.1990")).getText()).contains("Too many imports");
        verifyNoInteractions(importFileReader, friendService);
        verify(userStateService, never()).clearState(anyLong());
    }

    @BeforeEach
    void defaults() {
        lenient().when(abuseGuard.allowImport(anyLong())).thenReturn(true);
        lenient().when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.EN);
        lenient().when(userDateService.todayFor(anyLong())).thenReturn(LocalDate.now());
    }

    @Test
    @DisplayName("handle → enters bulk-add state so text or CSV upload can follow immediately")
    void handle_setsBulkAddState() {
        var result = handler.handle(update("/addmany"));

        verify(userStateService).setState(1L, BotState.WAITING_FOR_BULK_ADD);
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_CHOOSE));
        var markup = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(markup.getKeyboard().getLast().getFirst().getCallbackData())
                .isEqualTo(com.festiva.command.handler.MoreCommandHandler.CALLBACK_BACK);
    }

    @Test
    @DisplayName("promptPaste → sets WAITING_FOR_BULK_ADD and returns prompt with /cancel")
    void promptPaste_setsStateAndContainsCancelHint() {
        var result = handler.promptPaste(1L, 1L, Lang.EN);
        verify(userStateService).setState(1L, BotState.WAITING_FOR_BULK_ADD);
        assertThat(result.getText()).contains("/cancel");
        var markup = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(markup.getKeyboard().getFirst().getFirst().getCallbackData())
                .isEqualTo("NAV:add");
    }

    @Test
    @DisplayName("handleState with empty text → returns no-data error, state preserved")
    void handleState_emptyText_returnsNoDataError() {
        var result = handler.handleState(update("   "));
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ERROR_NO_DATA));
        verify(userStateService, never()).clearState(anyLong());
    }

    @Test
    @DisplayName("handleState with header-only CSV → returns no-data error, state preserved")
    void handleState_headerOnly_returnsNoDataError() {
        var result = handler.handleState(update("name,birthday,relationship"));
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ERROR_NO_DATA));
        verify(userStateService, never()).clearState(anyLong());
    }

    @Test
    @DisplayName("handleState with valid entries → adds friends, clears state, returns success")
    void handleState_validEntries_addsFriendsAndClearsState() {
        var result = handler.handleState(update("Alice,15.03.1990\nBob,22.07.1985"));
        verify(repository, times(2)).insert(any(Friend.class));
        verify(userStateService).clearState(1L);
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_SUCCESS, 2));
        var keyboard = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(keyboard.getKeyboard()).flatExtracting(row -> row)
                .filteredOn(button -> MessageBuilder.COFFEE_URL.equals(button.getUrl())).hasSize(1);
    }

    @Test
    @DisplayName("handleState success → message contains next-step hint")
    void handleState_success_containsNextStepHint() {
        var result = handler.handleState(update("Alice,15.03.1990"));
        assertThat(result.getText()).contains("/list");
    }

    @Test
    @DisplayName("handleState with errors → message contains errors section with /addmany hint")
    void handleState_withErrors_containsErrorsAndHint() {
        var result = handler.handleState(update("Alice,15.03.1990\nbad-line"));
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_SUCCESS, 1));
        assertThat(result.getText()).contains("/addmany");
    }

    @Test
    @DisplayName("handleState at friend cap → caps additions and adds cap error")
    void handleState_atCap_capsAndAddsCap() {
        List<Friend> full = new java.util.ArrayList<>();
        for (int i = 0; i < FriendService.FRIEND_CAP; i++) {
            full.add(new Friend("Person", LocalDate.of(1900 + i, 1, 1)));
        }
        when(repository.findByTelegramUserId(1L)).thenReturn(full);
        var result = handler.handleState(update("Alice,15.03.1990"));
        verify(repository, never()).insert(any(Friend.class));
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_CAP_EXCEEDED, 0, FriendService.FRIEND_CAP));
        assertThat(result.getReplyMarkup()).isNull();
    }

    @Test
    @DisplayName("handleState RU valid entry → returns RU success message")
    void handleState_ru_returnsRuSuccess() {
        when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.RU);
        var result = handler.handleState(update("Alice,15.03.1990"));
        assertThat(result.getText()).contains(Messages.get(Lang.RU, Messages.BULK_ADD_SUCCESS, 1));
    }

    @Test
    @DisplayName("handleState uses user-local today when validating future birthdays")
    void handleState_usesUserLocalToday() {
        when(userDateService.todayFor(1L)).thenReturn(LocalDate.of(2024, 3, 15));

        var result = handler.handleState(update("Alice,16.03.2024"));

        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ERROR_DATE_FUTURE, 1, "Alice"));
    }

    @Test
    void csvUploadUsesTheSameByteLimitAsTheReader() throws Exception {
        var request = update(null);
        var document = new org.telegram.telegrambots.meta.api.objects.Document();
        document.setMimeType("text/csv");
        document.setFileId("fixture");
        document.setFileSize((long) ImportFileReader.MAX_BYTES + 1);
        when(request.getMessage().hasDocument()).thenReturn(true);
        when(request.getMessage().getDocument()).thenReturn(document);
        assertThat(handler.handleState(request).getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_FILE_INVALID));
        verifyNoInteractions(importFileReader, friendService);

        document.setFileSize((long) ImportFileReader.MAX_BYTES);
        when(importFileReader.download("fixture")).thenReturn(List.of("name,birthday", "Fixture,29.02."));
        assertThat(handler.handleState(request).getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_SUCCESS, 1));
        verify(repository).insert(argThat((Friend friend) -> !friend.hasYear() && friend.getBirthDay() == 29));
    }

    @ParameterizedTest
    @EnumSource(Lang.class)
    void unknownRelationshipIsReportedAsUnsaved(Lang lang) {
        when(userPreferenceService.getLanguage(1L)).thenReturn(lang);
        var result = handler.handleState(update("Fixture,01.02.,UNKNOWN_RELATIONSHIP"));
        assertThat(result.getText()).contains(lang == Lang.EN ? "row was not saved" : "Запись не сохранена");
        verify(repository, never()).insert(any(Friend.class));
    }

    private Update update(String text) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(1L);
        lenient().when(message.hasText()).thenReturn(true);
        lenient().when(message.hasDocument()).thenReturn(false);
        lenient().when(message.getText()).thenReturn(text);
        Update update = mock(Update.class);
        when(update.getMessage()).thenReturn(message);
        return update;
    }

    @Test
    void fullBatchReadsAreBoundedRegardlessOfRowCount() {
        String rows = IntStream.range(0, 50).mapToObj(i -> "Row" + i + ",01.01.")
                .collect(Collectors.joining("\n"));
        var response = handler.handleState(update(rows));
        assertThat(response.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_SUCCESS, 50));
        verify(repository, times(50)).insert(any(Friend.class));
        verify(repository, atMost(2)).findByTelegramUserId(1L);
        verify(repository, never()).countByTelegramUserId(anyLong());
    }

    @Test
    void partialWriteReportsOnlyConfirmedRowsAndDoesNotRetry() {
        when(repository.insert(any(Friend.class))).thenAnswer(inv -> inv.getArgument(0))
                .thenThrow(new DataAccessResourceFailureException("private"));
        var result = handler.handleState(update("First,01.01.\nSecond,02.02."));
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.BULK_ADD_SUCCESS, 1))
                .contains("unconfirmed", "/list").doesNotContain("private", "Second");
        verify(repository, times(2)).insert(any(Friend.class));
        verify(userStateService).clearState(1L);
    }
}
