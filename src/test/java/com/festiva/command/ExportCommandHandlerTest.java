package com.festiva.command;

import com.festiva.command.handler.ExportCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("ExportCommandHandler")
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unused")
class ExportCommandHandlerTest extends MessagesTestSupport {

    @Mock FriendService friendService;
    @Mock UserPreferenceService userPreferenceService;
    @Mock TelegramClient telegramClient;
    @InjectMocks ExportCommandHandler handler;

    @BeforeEach
    void defaultLang() {
        lenient().when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.EN);
    }

    @Test
    @DisplayName("no friends → returns export-empty message")
    void noFriends_returnsEmptyMessage() {
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of());

        SendMessage result = handler.handle(update());

        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.EXPORT_EMPTY));
        assertThat(result.getReplyMarkup()).isNotNull();
    }

    @Test
    @DisplayName("with friends → sends document and returns null")
    void withFriends_sendsDocumentAndReturnsNull() throws Exception {
        when(friendService.getFriendsSortedByDayMonth(1L))
                .thenReturn(List.of(new Friend("Alice", LocalDate.of(1990, 3, 15))));

        SendMessage result = handler.handle(update());

        verify(telegramClient).execute(any(SendDocument.class));
        assertThat(result).isNull();
    }

    @Test
    @DisplayName("with friends → CSV contains relationship column header and value")
    void withFriends_csvContainsRelationshipColumn() throws Exception {
        Friend alice = new Friend("Alice", LocalDate.of(1990, 3, 15), Relationship.FRIEND);
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(alice));

        handler.handle(update());

        ArgumentCaptor<SendDocument> captor = ArgumentCaptor.forClass(SendDocument.class);
        verify(telegramClient).execute(captor.capture());
        byte[] bytes = captor.getValue().getDocument().getNewMediaStream().readAllBytes();
        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csv).contains("name,birthday,relationship");
        assertThat(csv).contains("friend");
    }

    @Test
    @DisplayName("no friends → export-empty message uses add-first-friend CTA")
    void noFriends_containsAddCta() {
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of());
        SendMessage result = handler.handle(update());
        assertThat(result.getText()).doesNotContain("/add");
        var markup = (org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup) result.getReplyMarkup();
        assertThat(markup.getKeyboard().getFirst().getFirst().getCallbackData())
                .isEqualTo(com.festiva.friend.api.FriendAction.ACTION_ADD);
    }

    @Test
    @DisplayName("no friends RU → returns RU export-empty message")
    void noFriends_ru_returnsRuMessage() {
        when(userPreferenceService.getLanguage(anyLong())).thenReturn(Lang.RU);
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of());
        assertThat(handler.handle(update()).getText())
                .contains(Messages.get(Lang.RU, Messages.EXPORT_EMPTY));
    }

    @Test
    @DisplayName("with friends → document caption points to import without slash-command hint")
    void withFriends_captionContainsImportHint() throws Exception {
        when(friendService.getFriendsSortedByDayMonth(1L))
                .thenReturn(List.of(new Friend("Alice", LocalDate.of(1990, 3, 15))));
        handler.handle(update());
        ArgumentCaptor<SendDocument> captor = ArgumentCaptor.forClass(SendDocument.class);
        verify(telegramClient).execute(captor.capture());
        assertThat(captor.getValue().getCaption()).contains("Import");
        assertThat(captor.getValue().getCaption()).doesNotContain("/addmany");
    }

    @Test
    @DisplayName("TelegramApiException → returns EXPORT_FAILED message")
    void telegramException_returnsExportFailed() throws Exception {
        when(friendService.getFriendsSortedByDayMonth(1L))
                .thenReturn(List.of(new Friend("Alice", LocalDate.of(1990, 3, 15))));
        when(telegramClient.execute(any(SendDocument.class)))
                .thenThrow(new org.telegram.telegrambots.meta.exceptions.TelegramApiException("fail"));
        SendMessage result = handler.handle(update());
        assertThat(result.getText()).contains(Messages.get(Lang.EN, Messages.EXPORT_FAILED));
        assertThat(result.getReplyMarkup()).isNotNull();
    }

    @Test
    @DisplayName("name with comma → quoted correctly in CSV")
    void nameWithComma_quotedInCsv() throws Exception {
        when(friendService.getFriendsSortedByDayMonth(1L))
                .thenReturn(List.of(new Friend("Smith, John", LocalDate.of(1985, 7, 22))));
        handler.handle(update());
        ArgumentCaptor<SendDocument> captor = ArgumentCaptor.forClass(SendDocument.class);
        verify(telegramClient).execute(captor.capture());
        byte[] bytes = captor.getValue().getDocument().getNewMediaStream().readAllBytes();
        assertThat(new String(bytes, StandardCharsets.UTF_8)).contains('"' + "Smith, John" + '"');
    }

    @Test
    @DisplayName("name with newline → quoted correctly in CSV")
    void nameWithNewline_quotedInCsv() throws Exception {
        when(friendService.getFriendsSortedByDayMonth(1L))
                .thenReturn(List.of(new Friend("Alice\nSmith", LocalDate.of(1985, 7, 22))));

        handler.handle(update());

        ArgumentCaptor<SendDocument> captor = ArgumentCaptor.forClass(SendDocument.class);
        verify(telegramClient).execute(captor.capture());
        byte[] bytes = captor.getValue().getDocument().getNewMediaStream().readAllBytes();
        assertThat(new String(bytes, StandardCharsets.UTF_8)).contains("\"Alice\nSmith\"");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void everyRelationshipSurvivesCsvExportAndReimportWithUnknownBirthYear(Lang lang) throws Exception {
        when(userPreferenceService.getLanguage(1L)).thenReturn(lang);
        var friends = java.util.Arrays.stream(Relationship.values())
                .map(relationship -> new Friend("Fixture " + relationship.name(), null, 3, 15, relationship))
                .toList();
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(friends);

        handler.handle(update());
        ArgumentCaptor<SendDocument> document = ArgumentCaptor.forClass(SendDocument.class);
        verify(telegramClient).execute(document.capture());
        String csv = new String(document.getValue().getDocument().getNewMediaStream().readAllBytes(), StandardCharsets.UTF_8);
        var records = csv.lines().skip(1).toList();
        var restored = new java.util.ArrayList<Friend>();
        int batchSize = com.festiva.friend.validation.BulkAddParser.MAX_ENTRIES;
        for (int start = 0; start < records.size(); start += batchSize) {
            var batch = new java.util.ArrayList<String>();
            batch.add("name,birthday,relationship");
            batch.addAll(records.subList(start, Math.min(start + batchSize, records.size())));
            var imported = com.festiva.friend.validation.BulkAddParser.parse(batch, java.util.Set.of(),
                    lang, LocalDate.of(2026, 12, 12));
            assertThat(imported.errors()).isEmpty();
            restored.addAll(imported.valid());
        }

        assertThat(restored).hasSameSizeAs(friends);
        assertThat(restored).extracting(Friend::getRelationship).containsExactly(Relationship.values());
        assertThat(restored).allSatisfy(friend -> {
            assertThat(friend.hasYear()).isFalse();
            assertThat(friend.getBirthMonthDay()).isEqualTo(java.time.MonthDay.of(3, 15));
        });
    }

    @Test
    void customLabelRoundTripsInOneNonFormulaCsvCell() throws Exception {
        Friend friend = new Friend("Test", null, 3, 15);
        String label = "=Chess, \"team\"";
        friend.setCustomRelationship(label);
        when(friendService.getFriendsSortedByDayMonth(1L)).thenReturn(List.of(friend));
        handler.handle(update());
        var document = ArgumentCaptor.forClass(SendDocument.class);
        verify(telegramClient).execute(document.capture());
        String csv = new String(document.getValue().getDocument().getNewMediaStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains(",\"custom:=Chess, ");
        var parsed = com.festiva.friend.validation.BulkAddParser.parse(csv.lines().toList(),
                java.util.Set.of(), Lang.EN, LocalDate.of(2026, 12, 12));
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.valid()).singleElement().satisfies(restored -> {
            assertThat(restored.getCustomRelationship()).isEqualTo(label);
            assertThat(restored.getRelationship()).isEqualTo(Relationship.OTHER);
        });
    }

    private Update update() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(1L);
        Update update = mock(Update.class);
        when(update.getMessage()).thenReturn(message);
        return update;
    }
}
