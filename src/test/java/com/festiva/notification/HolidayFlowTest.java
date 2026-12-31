package com.festiva.notification;

import com.festiva.MongoFixture;
import org.bson.Document;

import com.festiva.bot.CallbackResult;
import com.festiva.command.CommandHandler;
import com.festiva.command.CommandRouter;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.holiday.HolidayHandler;
import com.festiva.i18n.Lang;
import com.festiva.i18n.MessagesTestSupport;
import com.festiva.importing.PendingIcsImportService;
import com.festiva.state.BotState;
import com.festiva.state.UserSessionRepository;
import com.festiva.state.UserStateService;
import com.festiva.user.UserPreference;
import com.festiva.user.UserPreferenceRepository;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import com.mongodb.client.MongoClients;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class HolidayFlowTest extends MessagesTestSupport {
    private com.mongodb.client.MongoClient client;
    private MongoTemplate mongo;
    private UserPreferenceService preferences;
    private HolidayHandler handler;
    private CommandRouter router;
    private UserStateService sessions;
    private FriendService friends;
    private NotificationSender sender;

    @BeforeEach void setup() {
        client = MongoClients.create(MongoFixture.MONGO.getReplicaSetUrl());
        mongo = new MongoTemplate(client, "holiday_flow");
        mongo.getDb().drop();
        var factory = new MongoRepositoryFactory(mongo);
        preferences = new UserPreferenceService(factory.getRepository(UserPreferenceRepository.class), mongo);
        sessions = new UserStateService(factory.getRepository(UserSessionRepository.class),
                mock(FriendWorkflowSessionService.class), mock(PendingIcsImportService.class));
        friends = mock(FriendService.class);
        sender = mock(NotificationSender.class);
        var dates = mock(UserDateService.class);
        when(dates.todayFor(1L)).thenReturn(LocalDate.of(2026, 10, 5));
        handler = new HolidayHandler(preferences, sessions, friends, dates);
        router = new CommandRouter(sessions, preferences, List.of(handler, mock(CommandHandler.class)));
    }

    @AfterEach void close() { client.close(); }

    private String message(String text) {
        var update = new Update();
        var message = new Message();
        message.setChat(new Chat(1L, "private"));
        message.setFrom(new User(1L, "Fixture", false));
        message.setText(text);
        update.setMessage(message);
        return router.route(update).getText();
    }

    private CallbackResult tap(String action) {
        var screen = handler.handle("H:" + action, 1L, preferences.getLanguage(1));
        assertThat(screen.text).doesNotContain("holiday_").isNotBlank();
        assertThat(screen.markup).as(action).isNotNull();
        for (var row : screen.markup.getKeyboard()) for (var button : row) {
            assertThat(button.getText()).doesNotContain("holiday_");
            if (button.getCallbackData() != null)
                assertThat(button.getCallbackData().getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(64);
        }
        return screen;
    }

    private void tick(String utc) {
        var reminder = new BirthdayReminder(friends, sender, preferences,
                new ReminderMetrics(new SimpleMeterRegistry()), new ReminderJournal(mongo));
        reminder.checkBirthdaysForHour(ZonedDateTime.parse(utc), "scheduled");
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void optInCategoriesAndAnnualEventLifecycle(Lang lang) {
        preferences.setLanguage(1, lang);
        assertThat(message("/holidays")).contains(lang == Lang.RU ? "Выберите праздники" : "Choose which holidays");
        tap("cat:main:1");
        tap("cat:islam:0");
        tap("types");
        assertThat(preferences.holidaySubscribers()).isEmpty();
        tap("all:main");
        tap("all:work");
        assertThat(preferences.holidays(1).enabled()).hasSize(25);
        tap("none:main");
        tap("none:work");
        tap("new:custom");
        assertThat(message("31.02 <Example>")).contains("/cancel");
        assertThat(message("14.05.2018 <Example>")).contains("&lt;Example&gt;").doesNotContain("<Example>");
        String id = preferences.holidays(1).personal().keySet().iterator().next();
        assertThat(preferences.holidaySubscribers()).containsExactly(1L);
        tap("off:" + id);
        assertThat(tap("home").markup.getKeyboard().stream().flatMap(List::stream)
                .filter(b -> "H:cat:personal:0".equals(b.getCallbackData())).findFirst().orElseThrow().getText())
                .endsWith(" · 0");
        tap("on:" + id);
        assertThat(tap("home").markup.getKeyboard().stream().flatMap(List::stream)
                .filter(b -> "H:cat:personal:0".equals(b.getCallbackData())).findFirst().orElseThrow().getText())
                .endsWith(" · 1");
        tap("lead:7");
        tap("lead:0");
        tap("drop:1");
        assertThat(preferences.holidays(1).leads()).containsExactlyInAnyOrder(7, 0);
        assertThat(preferences.holidaySubscribers()).containsExactly(1L);
        assertThat(handler.handle("H:delete:" + id, 2L, lang).markup).isNull();
        assertThat(handler.handle("H:delete:teacher", 1L, lang).markup).isNull();
        assertThat(handler.handle("H:cat:main:-1", 1L, lang).markup).isNull();
        assertThat(handler.handle("H:+:" + id + ":unknown:0", 1L, lang).markup).isNull();
        tap("edit:" + id);
        assertThat(message("15.05 Annual")).contains("Annual");
        assertThat(preferences.holidays(1).enabled()).containsExactly(id);
        tap("cat:soon:0");
        var prompt = tap("confirm:" + id).markup.getKeyboard();
        String stale = prompt.getFirst().getFirst().getCallbackData();
        tap(prompt.getLast().getFirst().getCallbackData().substring(2));
        assertThat(handler.handle(stale, 1L, lang).markup).isNull();
        assertThat(preferences.holidays(1).personal()).containsKey(id);
        var current = tap("confirm:" + id).markup.getKeyboard().getFirst().getFirst().getCallbackData();
        assertThat(handler.handle(stale, 1L, lang).markup).isNull();
        tap(current.substring(2));
        assertThat(preferences.holidays(1).personal()).isEmpty();
        assertThat(preferences.holidaySubscribers()).isEmpty();
        assertThat(preferences.getLanguage(1)).isEqualTo(lang);
    }

    @Test void noBirthdaysRequiredAndRepeatedTicksCannotReplayTheSend() {
        tap("on:newyear");
        preferences.setTimezone(1, "Asia/Kathmandu");
        preferences.markLastNotifiedDate(1, LocalDate.of(2026,12,31));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        tick("2026-12-31T03:00Z");
        verifyNoInteractions(sender);
        tick("2026-12-31T03:15Z");
        tick("2026-12-31T03:15Z");
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        assertThat(new ReminderJournal(mongo).state("1:event:newyear:2027-01-01:1")).isEqualTo("ACCEPTED");
        tap("off:newyear");
        tick("2027-12-31T03:15Z");
        verifyNoMoreInteractions(sender);
    }

    @Test void linkedContactsStayPrivateAndUncertainSendsAreNeverRetried() {
        var contact = new Friend("A <B>", LocalDate.of(1995, 1, 2), Relationship.MUM);
        contact.setId("abcdef0123456789abcdef01");
        contact.setTelegramUsername("test_contact");
        when(friends.getFriends(1L)).thenReturn(List.of(contact));
        when(friends.getFriendsByUserIds(List.of(1L))).thenReturn(Map.of(1L, List.of(contact)));
        preferences.setLanguage(1, Lang.RU);
        tap("new:wedding");
        message("08.03.2000 Anniversary");
        String id = preferences.holidays(1).personal().keySet().iterator().next();
        tap("people:" + id + ":0");
        tap("+:" + id + ":" + contact.getId() + ":0");
        tap("on:" + id);
        tick("2027-03-07T09:00Z");
        tick("2027-03-07T09:00Z");
        var text = ArgumentCaptor.forClass(String.class);
        var actions = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(sender).send(eq(1L), text.capture(), actions.capture());
        assertThat(text.getValue()).contains("Завтра", "A &lt;B&gt;", "Мама", "27 лет");
        assertThat(actions.getValue().getKeyboard().getFirst().getLast().getUrl()).isEqualTo("https://t.me/test_contact");
        assertThat(new ReminderJournal(mongo).state("1:event:" + id + ":2027-03-08:1")).isEqualTo("UNKNOWN");
        assertThat(mongo.getCollection("reminder_scans").countDocuments()).isEqualTo(2);
        for (var scan : mongo.getCollection("reminder_scans").find()) {
            assertThat(scan.getString("state")).isEqualTo("FAILED");
            assertThat(scan.getInteger("failures")).isEqualTo(1);
            assertThat(scan.getInteger("expected")).isEqualTo(1);
            assertThat(scan.getInteger("accepted")).isZero();
        }
        when(friends.getFriends(1L)).thenReturn(List.of());
        assertThat(tap("view:" + id).text).doesNotContain("A &lt;B&gt;");
    }

    @Test void twoIntervalsAcrossSpringAndAutumnObserveLocalTime() {
        preferences.setTimezone(1, "Europe/Berlin");
        preferences.setNotifyHour(1, 2);
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        for (String input : List.of("29.03 Spring", "25.10 Autumn")) {
            tap("new:custom");
            message(input);
        }
        for (String id : preferences.holidays(1).personal().keySet()) tap("on:" + id);
        tap("lead:0");
        tick("2026-03-28T01:00Z");
        tick("2026-03-29T01:00Z");
        tick("2026-10-25T00:00Z");
        tick("2026-10-25T01:00Z");
        verify(sender, times(2)).send(eq(1L), contains("Spring"), isNull());
        verify(sender).send(eq(1L), contains("Autumn"), isNull());
    }

    @Test void editsPreserveOtherSettingsAndRejectStaleWrites() {
        tap("on:teacher");
        var stale = preferences.holidays(1);
        preferences.setNotifyHour(1, 18);
        tap("on:mother");
        assertThat(preferences.saveHolidays(1, stale)).isFalse();
        assertThat(preferences.getNotifyHour(1)).isEqualTo(18);
        assertThat(preferences.holidays(1).enabled()).containsExactlyInAnyOrder("teacher", "mother");
        preferences.deletePreferences(1);
        assertThat(mongo.findById(1L, UserPreference.class)).isNull();
    }

    private void arrangeBirthdayAndHoliday() {
        tap("on:newyear");
        var f = new Friend("Fixture", LocalDate.of(2000, 12, 31));
        f.setId("test");
        when(friends.getAllUserIds()).thenReturn(List.of(1L));
        when(friends.getFriendsByUserIds(List.of(1L))).thenReturn(Map.of(1L, List.of(f)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
    }

    @Test void failedBirthdayMarkerDoesNotStrandAnIndependentHolidayOrReplayAfterRestart() {
        arrangeBirthdayAndHoliday();
        var healthy = preferences;
        preferences = spy(healthy);
        doThrow(new IllegalStateException()).when(preferences).markLastNotifiedDate(1, LocalDate.of(2026, 12, 31));
        tick("2026-12-31T09:00Z");
        assertThat(mongo.getCollection("reminder_scans").find().first())
                .containsEntry("state", "FAILED").containsEntry("failures", 1)
                .containsEntry("expected", 2).containsEntry("accepted", 2);
        preferences = healthy;
        tick("2026-12-31T09:00Z");
        assertThat(mongo.getCollection("reminder_scans").countDocuments(new Document("state", "SUCCESS"))).isOne();
        verify(sender).send(eq(1L), contains("Fixture"), any());
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        verifyNoMoreInteractions(sender);
    }

    @Test void birthdayAndHolidayCanShareAUserAndDayWithoutReplayingEither() {
        arrangeBirthdayAndHoliday();
        tick("2026-12-31T09:00Z");
        tick("2026-12-31T09:00Z");
        verify(sender).send(eq(1L), contains("Fixture"), any());
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        verifyNoMoreInteractions(sender);
        assertThat(mongo.getCollection("reminder_occurrences").countDocuments()).isEqualTo(2);
        for (var row : mongo.getCollection("reminder_scans").find()) {
            assertThat(row.getString("state")).isEqualTo("SUCCESS");
            assertThat(row.getInteger("expected")).isEqualTo(row.getInteger("accepted"));
        }
    }

    @Test void unsupportedHolidayLeadNeverSendsAnUntranslatedReminder() {
        tap("on:newyear");
        var settings = preferences.holidays(1);
        settings.leads().add(2);
        assertThat(preferences.saveHolidays(1, settings)).isTrue();
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);

        tick("2026-12-30T09:00Z");
        verifyNoInteractions(sender);
        tick("2026-12-31T09:00Z");
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        verifyNoMoreInteractions(sender);
        assertThat(mongo.getCollection("reminder_scans").countDocuments(new Document("state", "FAILED"))).isEqualTo(2);
    }

    @Test void unusableHolidayTimingCannotLookLikeAQuietSuccessfulScan() {
        tap("on:newyear");
        var settings = preferences.holidays(1);
        settings.leads().clear();
        assertThat(preferences.saveHolidays(1, settings)).isTrue();
        tick("2026-12-31T09:00Z");
        verifyNoInteractions(sender);
        assertThat(mongo.getCollection("reminder_scans").find().first()).containsEntry("state", "FAILED");
    }

    @Test void brokenHolidayRenderingNeverClaimsASendOrSuppressesAnotherTargetDate() {
        tap("on:newyear");
        tap("on:eve");
        tap("lead:0");
        var settings = preferences.holidays(1);
        settings.contacts().put("eve", null);
        assertThat(preferences.saveHolidays(1, settings)).isTrue();
        var f = new Friend("Contact", LocalDate.of(2000, 5, 1));
        f.setId("fixture");
        when(friends.getFriendsByUserIds(List.of(1L))).thenReturn(Map.of(1L, List.of(f)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);

        tick("2026-12-31T09:00Z");

        var receipt = mongo.getCollection("reminder_occurrences")
                .find(new Document("_id", "1:event:eve:2026-12-31:0")).first();
        assertThat(receipt).containsEntry("attempted", false).containsEntry("state", "EXPECTED")
                .doesNotContainKey("attemptedAt");
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        verifyNoMoreInteractions(sender);
        assertThat(mongo.getCollection("reminder_scans").find().first())
                .containsEntry("state", "FAILED").containsEntry("accepted", 1).containsEntry("expected", 2);
    }

    @Test void corruptEventFailsTheScanWithoutSuppressingValidReminders() {
        var settings = preferences.holidays(1);
        settings.enabled().add("nonexistent");
        settings.enabled().add("newyear");
        assertThat(preferences.saveHolidays(1, settings)).isTrue();
        var f = new Friend("Birthday", LocalDate.of(2000, 12, 31));
        f.setId("test");
        when(friends.getFriendsByUserIds(List.of(1L))).thenReturn(Map.of(1L, List.of(f)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        tick("2026-12-31T09:00Z");
        tick("2026-12-31T09:00Z");
        verify(sender).send(eq(1L), contains("Birthday"), any());
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        verifyNoMoreInteractions(sender);
        assertThat(mongo.getCollection("reminder_scans").countDocuments()).isEqualTo(2);
        for (var scan : mongo.getCollection("reminder_scans").find()) {
            assertThat(scan.getString("state")).isEqualTo("FAILED");
            assertThat(scan.getInteger("failures")).isEqualTo(1);
            assertThat(scan.getInteger("expected")).isEqualTo(scan.getInteger("accepted"));
        }
    }

    @Test void invalidHolidayActionsPreserveTheCurrentPersonalDatePrompt() {
        tap("new:custom");
        for (String data : List.of("H:cat:main:-1", "H:view:missing", "H:set:main:0:missing"))
            assertThat(handler.handle(data, 1, Lang.EN).markup).isNull();
        assertThat(sessions.getState(1)).isEqualTo(BotState.WAITING_FOR_EVENT);
        assertThat(message("04.05 Fixture")).contains("Fixture");
        assertThat(preferences.holidays(1).personal()).hasSize(1);
        tap("new:custom");
        tap("home");
        assertThat(sessions.getState(1)).isEqualTo(BotState.IDLE);
    }

    private List<Friend> arrangeContacts() {
        var contacts = new java.util.ArrayList<Friend>();
        for (int index = 0; index < 9; index++) {
            var f = new Friend("Fixture " + index, LocalDate.of(2000, 12, 1), index == 8 ? Relationship.MUM : Relationship.FRIEND);
            f.setId("user" + index);
            contacts.add(f);
        }
        when(friends.getFriends(1L)).thenReturn(contacts);
        return contacts;
    }

    @Test void removedContactsCannotStrandHolidayPagesOrBeRelinkedFromOldButtons() {
        var contacts = arrangeContacts();
        var settings = preferences.holidays(1);
        settings.contacts().put("mother", contacts.stream().map(Friend::getId).collect(java.util.stream.Collectors.toSet()));
        assertThat(preferences.saveHolidays(1, settings)).isTrue();
        tap("show:mother:1");
        contacts.removeLast();
        assertThat(tap("show:mother:1").markup.getKeyboard()).hasSize(9);
        assertThat(tap("people:mother:1").markup.getKeyboard().getFirst().getFirst().getCallbackData())
                .isEqualTo("H:-:mother:user0:0");
        assertThat(handler.handle("H:+:mother:user8:0", 1, Lang.EN).markup).isNull();
        assertThat(handler.handle("H:-:mother:user0:1", 1, Lang.RU).markup).isNull();
        assertThat(preferences.holidays(1).contacts().get("mother")).hasSize(9);
        tap("-:mother:user0:0");
        assertThat(preferences.holidays(1).contacts().get("mother")).hasSize(7).doesNotContain("user8", "user0");
    }

    @Test void matchesAreSuggestedButContactSelectionIsAlwaysExplicit() {
        arrangeContacts();
        var first = tap("people:mother:0").markup.getKeyboard().getFirst().getFirst();
        assertThat(first.getCallbackData()).isEqualTo("H:+:mother:user8:0");
        assertThat(preferences.holidays(1).contacts()).isEmpty();
        tap("+:mother:user8:0");
        tap("+:mother:user6:1");
        assertThat(tap("show:mother:0").markup.getKeyboard()).hasSize(3);
        tap("-:mother:user6:1");
        assertThat(preferences.holidays(1).contacts().get("mother")).containsExactly("user8");
        tap("-:mother:user8:0");
        assertThat(preferences.holidays(1).contacts()).isEmpty();
        assertThat(preferences.holidaySubscribers()).isEmpty();
    }

    @Test void isolatedRestorePreservesEnabledDatesAndReplayBarrier() throws Exception {
        tap("new:custom");
        message("08.03 Saved event");
        tap("hour:16");
        tap("lead:14");
        tap("pause");
        var id = preferences.holidays(1).personal().keySet().iterator().next();
        tap("on:" + id);
        var journal = new ReminderJournal(mongo);
        var today = LocalDate.of(2027, 3, 7);
        String scan = journal.start("scheduled", Instant.now());
        String occurrence = journal.eventDecision(scan, 1, id, today.plusDays(1), 1, today, "UTC", "EXPECTED").occurrence();
        assertThat(journal.claim(occurrence)).isTrue();
        journal.outcome(occurrence, "UNKNOWN");
        journal.complete(scan, false, 1, 0, 1, new ReminderJournal.Coverage());
        assertThat(MongoFixture.MONGO.execInContainer("mongodump", "--db=holiday_flow", "--archive=/tmp/holiday.archive").getExitCode()).isZero();
        assertThat(MongoFixture.MONGO.execInContainer("mongorestore", "--archive=/tmp/holiday.archive", "--nsFrom=holiday_flow.*",
                "--nsTo=restored_holidays.*", "--drop").getExitCode()).isZero();
        var restored = new MongoTemplate(client, "restored_holidays");
        var settings = restored.findById(1L, UserPreference.class).getHolidays();
        assertThat(settings.isPaused()).isTrue();
        assertThat(settings.hour()).isEqualTo(16);
        assertThat(settings.leads()).containsExactlyInAnyOrder(1, 14);
        var event = settings.upcoming(today, Lang.EN).events().getFirst();
        assertThat(event.title()).contains("Saved event");
        assertThat(event.date()).isEqualTo(today.plusDays(1));
        var recovered = new ReminderJournal(restored);
        assertThat(recovered.state(occurrence)).isEqualTo("UNKNOWN");
        assertThat(recovered.claim(occurrence)).isFalse();
        verifyNoInteractions(sender);
        restored.getDb().drop();
        MongoFixture.MONGO.execInContainer("rm", "/tmp/holiday.archive");
    }

    @Test void backKeepsTheOriginalCategoryForSharedHolidaysAndTheUpcomingScreen() {
        tap("on:teacher");
        for (String group : List.of("work", "soon")) {
            var category = tap("cat:" + group + ":0");
            String callback = category.markup.getKeyboard().stream().flatMap(List::stream)
                    .map(b -> b.getCallbackData()).filter(s -> s.startsWith("H:view:teacher")).findFirst().orElseThrow();
            var detail = tap(callback.substring(2));
            assertThat(detail.markup.getKeyboard().stream().flatMap(List::stream).map(b -> b.getCallbackData()))
                    .contains("H:cat:" + group + ":0");
        }
    }

    @Test void togglingAnEventKeepsTheUpcomingReturnPage() {
        tap("on:teacher");
        var detail = tap("view:teacher:UP:30:other:2");
        String toggle = detail.markup.getKeyboard().getFirst().getFirst().getCallbackData();
        var disabled = tap(toggle.substring(2));
        assertThat(preferences.holidays(1).enabled()).doesNotContain("teacher");
        assertThat(disabled.markup.getKeyboard().stream().flatMap(List::stream).map(b -> b.getCallbackData()))
                .contains("UP:30:other:2");
        handler.handle("H:on:teacher:H:delete:teacher", 1L, Lang.EN);
        assertThat(preferences.holidays(1).enabled()).doesNotContain("teacher");
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void quickSetupIsOptionalPrivateAndCanBeAppliedOnlyOnce(Lang lang) {
        String token = preferences.beginHolidaySetup(1, 1234);
        assertThat(token).isNotNull();
        assertThat(preferences.beginHolidaySetup(1, 1234)).isNull();
        preferences.setLanguage(1, lang);
        var draft = com.festiva.holiday.HolidaySetup.first(token, lang);
        var buttons = draft.markup.getKeyboard();
        assertThat(buttons.getFirst().getFirst().getText()).startsWith("✅");
        var apply = buttons.get(buttons.size() - 2).getFirst().getCallbackData();
        assertThat(handler.handle(apply, 2, lang).markup).isNull();
        assertThat(preferences.holidaySubscribers()).isEmpty();
        tap(apply.substring(2));
        assertThat(preferences.holidays(1).enabled()).containsExactlyInAnyOrder("newyear","valentine","women","friendship","eve");
        assertThat(preferences.holidays(1).leads()).containsExactlyInAnyOrder(0,1);
        tap("disable:international");
        assertThat(handler.handle(apply, 1, lang).markup).isNull();
        assertThat(preferences.holidays(1).enabled()).isEmpty();
        String skip = preferences.beginHolidaySetup(2, 1234);
        handler.handle("H:apply:" + skip + ":0", 2, lang);
        assertThat(preferences.holidays(2).enabled()).isEmpty();
        assertThat(preferences.beginHolidaySetup(2, 1234)).isNull();
    }

    @Test void existingUsersKeepSelectionsAndOldDocumentsFollowTheirBirthdayHour() {
        preferences.setNotifyHour(1, 15);
        assertThat(preferences.beginHolidaySetup(1, 1234)).isNull();
        var legacy = new Friend("Fixture", 2000, 1, 1);
        legacy.setTelegramUserId(2);
        mongo.insert(legacy);
        assertThat(preferences.beginHolidaySetup(2, 1234)).isNull();
        tap("on:teacher");
        mongo.getCollection("user_preferences").updateOne(new org.bson.Document("_id", 1L),
                new org.bson.Document("$unset", new org.bson.Document("holidays.paused", "")
                        .append("holidays.hour", "").append("holidays.setupId", "")));
        var previous = preferences.holidays(1);
        assertThat(previous.isPaused()).isFalse();
        assertThat(previous.effectiveHour(preferences.getNotifyHour(1))).isEqualTo(15);
        assertThat(previous.enabled()).containsExactly("teacher");
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void oneTapGroupChangesKeepThePageAndShareAStableHolidayId(Lang lang) {
        preferences.setLanguage(1, lang);
        assertThat(tap("manage").text).contains("09:00", "87");
        var group = tap("group:main:1");
        var toggle = group.markup.getKeyboard().getFirst().getFirst().getCallbackData();
        assertThat(toggle).startsWith("H:set:main:1:");
        var changed = tap(toggle.substring(2));
        assertThat(changed.markup.getKeyboard().getFirst().getFirst().getCallbackData())
                .isEqualTo(toggle.replace(":set:", ":unset:"));
        tap(toggle.substring(2));
        assertThat(preferences.holidays(1).enabled()).hasSize(1);
        tap("enable:main");
        tap("enable:orthodox");
        assertThat(preferences.holidays(1).enabled()).containsOnlyOnce("christmas");
        tap("disable:orthodox");
        assertThat(preferences.holidays(1).enabled()).doesNotContain("christmas").contains("teacher");
        assertThat(handler.handle("H:set:british:0:teacher", 1L, lang).markup).isNull();
        assertThat(handler.handle("H:hour:24", 1L, lang).markup).isNull();
        tap("enable:british");
        tap("enable:catholic");
        assertThat(preferences.holidays(1).enabled()).containsOnlyOnce("decchristmas", "westereaster");
        tap("group:british:1");
        tap("settings");
        tap("hours");
    }

    @Test void pauseAndCustomHolidayHourNeverChangeBirthdayDelivery() {
        var birthday = new Friend("Birthday", 2000, 12, 31);
        birthday.setId("sample");
        when(friends.getAllUserIds()).thenReturn(List.of(1L));
        when(friends.getFriendsByUserIds(List.of(1L))).thenReturn(Map.of(1L, List.of(birthday)));
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        tap("on:newyear");
        tap("hour:13");
        tap("lead:3");
        tap("lead:14");
        tap("pause");
        tick("2026-12-31T09:00Z");
        tick("2026-12-31T13:00Z");
        verify(sender).send(eq(1L), contains("Birthday"), any());
        verifyNoMoreInteractions(sender);
        assertThat(preferences.holidays(1).enabled()).containsExactly("newyear");
        assertThat(preferences.holidays(1).leads()).containsExactlyInAnyOrder(1,3,14);
        tap("resume");
        tick("2026-12-31T13:00Z");
        verify(sender).send(eq(1L), contains("New Year"), isNull());
        verifyNoMoreInteractions(sender);
        assertThat(preferences.getNotifyHour(1)).isEqualTo(9);
        tap("hour:default");
        assertThat(preferences.holidays(1).hour()).isNull();
    }

    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void oneMessageForSameDayRetainsIndividualReceiptsAndDoesNotReplay(boolean accepted) {
        tap("on:newyear");
        tap("new:custom");
        message("01.01 A <B>");
        var id = preferences.holidays(1).personal().keySet().iterator().next();
        when(sender.send(anyLong(), anyString(), any())).thenReturn(accepted);
        tick("2026-12-31T09:00Z");
        tick("2026-12-31T09:00Z");
        var body = ArgumentCaptor.forClass(String.class);
        verify(sender).send(eq(1L), body.capture(), any());
        assertThat(body.getValue()).contains("A &lt;B&gt;", "New Year");
        verifyNoMoreInteractions(sender);
        var journal = new ReminderJournal(mongo);
        for (var key : List.of(id,"newyear")) {
            assertThat(journal.state("1:event:" + key + ":2027-01-01:1")).isEqualTo(accepted ? "ACCEPTED" : "UNKNOWN");
        }
        for (var row : mongo.getCollection("reminder_scans").find()) {
            assertThat(row.getInteger("expected")).isEqualTo(2);
            assertThat(row.getInteger("accepted")).isEqualTo(accepted ? 2 : 0);
            assertThat(row.getString("state")).isEqualTo(accepted ? "SUCCESS" : "FAILED");
        }
    }

    @Test void aNewEventDoesNotReplayAnUncertainOneOnTheSameDate() {
        tap("on:newyear");
        when(sender.send(anyLong(), anyString(), any())).thenReturn(false, true);
        tick("2026-12-31T09:00Z");
        tap("new:custom");
        message("01.01 New fixture");
        tick("2026-12-31T09:00Z");

        var messages = ArgumentCaptor.forClass(String.class);
        verify(sender, times(2)).send(eq(1L), messages.capture(), any());
        assertThat(messages.getAllValues().getFirst()).contains("New Year");
        assertThat(messages.getAllValues().getLast()).contains("New fixture").doesNotContain("New Year");
        var evidence = ReminderEvidence.inspect(mongo.getDb());
        assertThat(evidence.unresolved()).isOne();
        assertThat(evidence.accepted()).isOne();
        assertThat(evidence.missing()).isZero();
    }

    @Test void aBlockedHolidayGroupStaysSilentUntilUnblockedAndOnlyFutureRemindersResume() {
        tap("on:newyear");
        tap("new:custom");
        message("01.01 Annual");
        when(sender.send(anyLong(), anyString(), any()))
                .thenThrow(new NotificationSender.RecipientUnavailableException()).thenReturn(true);
        tick("2026-12-31T09:00Z");
        assertThat(mongo.getCollection("reminder_occurrences").countDocuments(new Document("state","BLOCKED"))).isEqualTo(2);
        tick("2027-12-31T09:00Z");
        verify(sender).send(anyLong(), anyString(), any());
        preferences.telegramAccess(1, java.time.Instant.now().getEpochSecond() + 1, false);
        tick("2028-12-31T09:00Z");
        verify(sender,times(2)).send(anyLong(), anyString(), any());
        assertThat(mongo.getCollection("reminder_occurrences").countDocuments(new Document("state","ACCEPTED"))).isEqualTo(2);
    }

    @Test void separateTargetDatesUseSeparateMessagesAndNewLeadsWorkInLocalTime() {
        preferences.setTimezone(1, "Asia/Kathmandu");
        tap("hour:10");
        tap("lead:14");
        tap("lead:3");
        tap("on:newyear");
        tap("new:custom");
        message("21.12 Test");
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        tick("2026-12-18T04:00Z");
        verifyNoInteractions(sender);
        tick("2026-12-18T04:15Z");
        verify(sender).send(eq(1L), contains("In two weeks"), isNull());
        verify(sender).send(eq(1L), contains("In three days"), isNull());
        verifyNoMoreInteractions(sender);
    }

    @ParameterizedTest @EnumSource(Lang.class)
    void regionalButtonsShareSelectionsAndKeepBankDaysSeparate(Lang lang) {
        preferences.setLanguage(1L, lang);
        for (String mode : List.of("group", "cat")) {
            var menu = tap(mode + ":british:0");
            assertThat(menu.markup.getKeyboard().stream().flatMap(List::stream).map(b -> b.getCallbackData()))
                    .contains("H:" + mode + ":england:0", "H:" + mode + ":wales:0", "H:" + mode + ":scotland:0",
                            "H:" + mode + ":ni:0", "H:" + mode + ":uk:0", "H:" + mode + ":bank:0");
            assertThat(tap(mode + ":scotland:0").markup.getKeyboard().getLast().getFirst().getCallbackData())
                    .isEqualTo("H:" + mode + ":british:0");
        }
        tap("enable:scotland");
        assertThat(preferences.holidays(1).enabled()).contains("scotsummer", "secondsub", "burns", "hogmanay")
                .doesNotContain("summerbank", "eastermonday", "george", "david");
        tap("enable:ni");
        tap("enable:england");
        tap("enable:wales");
        assertThat(preferences.holidays(1).enabled()).containsOnlyOnce("george", "patrick", "david", "xmassub");
        tap("disable:british");
        assertThat(preferences.holidays(1).enabled()).isEmpty();
        assertThat(handler.handle("H:set:england:0:scotsummer", 1, lang).markup).isNull();
        tap("set:bank:0:boxingsub");
        tap("set:england:0:boxingsub");
        assertThat(preferences.holidays(1).enabled()).containsExactly("boxingsub");
        when(sender.send(anyLong(), anyString(), any())).thenReturn(true);
        tick("2026-12-25T09:00Z");
        verifyNoInteractions(sender);
        tick("2026-12-27T09:00Z");
        tick("2026-12-27T09:00Z");
        verify(sender).send(eq(1L), contains(lang == Lang.EN ? "Boxing Day substitute" : "Перенос Дня подарков"), isNull());
        verifyNoMoreInteractions(sender);
        assertThat(new ReminderJournal(mongo).state("1:event:boxingsub:2026-12-28:1")).isEqualTo("ACCEPTED");
    }

    @Test void sameHolidayAfterUnblockIsNotANewFailure() {
        tap("on:newyear");
        when(sender.send(anyLong(), anyString(), any())).thenThrow(new NotificationSender.RecipientUnavailableException());
        tick("2026-12-31T09:00Z");
        preferences.telegramAccess(1, Instant.now().getEpochSecond() + 1, false);
        tick("2026-12-31T09:00Z");
        verify(sender).send(anyLong(), anyString(), any());
        assertThat(mongo.getCollection("reminder_scans").countDocuments(new Document("state", "SUCCESS"))).isEqualTo(2);
        assertThat(ReminderEvidence.inspect(mongo.getDb()).missing()).isZero();
    }
}
