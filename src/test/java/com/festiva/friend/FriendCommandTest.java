package com.festiva.friend;

import com.festiva.IntegrationTestBase;
import com.festiva.bot.CallbackQueryHandler;
import com.festiva.command.CommandRouter;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.handler.DatePickerKeyboard;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.handler.EditCallbackHandler;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.UserSessionRepository;
import com.festiva.state.UserStateService;
import com.festiva.user.UserPreferenceRepository;
import com.festiva.user.api.UserPreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Friend commands (integration)")
@SuppressWarnings("unused")
class FriendCommandTest extends IntegrationTestBase {

    private static final Lang L = Lang.RU;

    @Autowired CommandRouter commandRouter;
    @Autowired CallbackQueryHandler callbackQueryHandler;
    @Autowired FriendService friendService;
    @Autowired FriendMongoRepository friendMongoRepository;
    @Autowired UserStateService userStateService;
    @Autowired UserSessionRepository userSessionRepository;
    @Autowired UserPreferenceRepository userPreferenceRepository;
    @Autowired UserPreferenceService userPreferenceService;

    @BeforeEach
    void clean() {
        friendMongoRepository.deleteAll();
        userSessionRepository.deleteAll();
        userPreferenceRepository.deleteAll();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/add@fixture_bot ", "  /add\t", "/add\n"})
    void routedQuickAddPreservesArgumentsAndStillRequiresConfirmation(String command) {
        long user = 1L;
        var preview = send(user, command + "Alex 29.02.2000");
        assertThat(friendService.getFriends(user)).isEmpty();

        click(user, action(preview, "QA:save:"));
        assertThat(friendService.getFriends(user)).singleElement().satisfies(friend -> {
            assertThat(friend.getName()).isEqualTo("Alex");
            assertThat(friend.getBirthDay()).isEqualTo(29);
        });
    }

    @Test
    @DisplayName("/add → name → year/month/day callbacks → persists friend and confirms")
    void addFriend_persistsAndConfirms() {
        userPreferenceService.setLanguage(1L, L);

        commandRouter.route(update(1L, "/add"));
        commandRouter.route(update(1L, "Alice"));
        callbackQueryHandler.handle(callback(1L, DatePickerKeyboard.DATE_YEAR_PREFIX + "1990"));
        callbackQueryHandler.handle(callback(1L, DatePickerKeyboard.DATE_MONTH_PREFIX + "6"));
        callbackQueryHandler.handle(callback(1L, DatePickerKeyboard.DATE_DAY_PREFIX + "15"));
        EditMessageText result = callbackQueryHandler.handle(callback(1L, "RELATIONSHIP_FRIEND"));

        Friend saved = friendService.getFriends(1L).getFirst();
        assertThat(saved.getName()).isEqualTo("Alice");
        assertThat(saved.getBirthDate()).isEqualTo(LocalDate.of(1990, 6, 15));
        assertThat(result.getText()).isEqualTo("""
                ✅ Добавлено!
                👤 Alice
                📅 15 июня 1990
                💞 Друг""");
    }

    @Test
    void navigateAddAndEditInPlaceWithoutSavingIntermediateSteps() {
        long user = 78L;
        userPreferenceService.setLanguage(user, L);
        commandRouter.route(update(user, "/add"));
        commandRouter.route(update(user, "Alex"));
        callbackQueryHandler.handle(callback(user, DatePickerKeyboard.DATE_SKIP_YEAR));
        callbackQueryHandler.handle(callback(user, DatePickerKeyboard.DATE_MONTH_PREFIX + "2"));
        var home = callbackQueryHandler.handle(callback(user, DatePickerKeyboard.DATE_DAY_PREFIX + "29"));
        var relatives = tap(user, home, "🌳 Родственники");
        var second = tap(user, relatives, "▶️");
        var back = tap(user, second, "← Назад к категориям");
        var friends = tap(user, back, "👫 Друзья");
        assertThat(friendService.getFriends(user)).isEmpty();
        tap(user, friends, "🧸 Друг / подруга детства");
        Friend saved = friendService.getFriends(user).getFirst();
        assertThat(saved.getRelationship()).isEqualTo(Relationship.CHILDHOOD_FRIEND);
        assertThat(saved.hasYear()).isFalse();
        assertThat(saved.getBirthMonthDay()).isEqualTo(java.time.MonthDay.of(2, 29));

        var edit = callbackQueryHandler.handle(callback(user, EditCallbackHandler.EDIT_FIELD_REL + saved.getId()));
        var last = tap(user, tap(user, tap(user, edit, "🌳 Родственники"), "▶️"), "▶️");
        assertThat(friendService.getFriends(user).getFirst().getRelationship()).isEqualTo(Relationship.CHILDHOOD_FRIEND);
        tap(user, last, "👨 Отчим");
        assertThat(friendService.getFriends(user)).singleElement().satisfies(friend -> {
            assertThat(friend.getId()).isEqualTo(saved.getId());
            assertThat(friend.getRelationship()).isEqualTo(Relationship.STEPDAD);
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void relativesShortcutsPreserveTheBirthdayAcrossAddAndEdit(Lang lang) {
        long user = 79L;
        boolean english = lang == Lang.EN;
        userPreferenceService.setLanguage(user, lang);
        commandRouter.route(update(user, "/add"));
        commandRouter.route(update(user, "Alex"));
        click(user, DatePickerKeyboard.DATE_SKIP_YEAR);
        click(user, DatePickerKeyboard.DATE_MONTH_PREFIX + "3");
        var home = click(user, DatePickerKeyboard.DATE_DAY_PREFIX + "15");
        String relatives = english ? "🌳 Relatives" : "🌳 Родственники";
        var laws = tap(user, tap(user, home, relatives), english ? "💍 More in-laws" : "💍 Родня мужа и жены");
        assertThat(friendService.getFriends(user)).isEmpty();
        tap(user, laws, english ? "👩 Husband's mother" : "👩 Свекровь");
        var saved = friendService.getFriends(user).getFirst();
        assertThat(saved.getRelationship()).isEqualTo(Relationship.HUSBANDS_MOTHER);

        var edit = click(user, EditCallbackHandler.EDIT_FIELD_REL + saved.getId());
        var cousins = tap(user, tap(user, edit, relatives),
                english ? "🌿 Cousins & stepsiblings" : "🌿 Двоюродные и сводные");
        tap(user, cousins, english ? "👧 Female cousin" : "👧 Двоюродная сестра");
        assertThat(friendService.getFriends(user)).singleElement().satisfies(friend -> {
            assertThat(friend.getId()).isEqualTo(saved.getId());
            assertThat(friend.getBirthMonthDay()).isEqualTo(java.time.MonthDay.of(3, 15));
            assertThat(friend.hasYear()).isFalse();
            assertThat(friend.getRelationship()).isEqualTo(Relationship.FEMALE_COUSIN);
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void editCanReachExtendedRelativesAndDistinguishHalfSiblingsFromStepsiblings(Lang lang) {
        long user = 80L;
        boolean english = lang == Lang.EN;
        userPreferenceService.setLanguage(user, lang);
        var preview = send(user, "/add Alex 15.03 stepbrother");
        click(user, action(preview, "QA:save:"));
        var friend = friendService.getFriends(user).getFirst();
        assertThat(friend.getRelationship()).isEqualTo(Relationship.STEPBROTHER);
        var edit = click(user, EditCallbackHandler.EDIT_FIELD_REL + friend.getId());
        var relatives = tap(user, edit, english ? "🌳 Relatives" : "🌳 Родственники");
        var extended = tap(user, relatives, english ? "🌱 Extended family" : "🌱 Дальняя родня");
        tap(user, extended, english ? "👧 Great-niece" : "👧 Внучатая племянница");
        assertThat(friendService.getFriends(user).getFirst().getRelationship()).isEqualTo(Relationship.GREAT_NIECE);

        edit = click(user, EditCallbackHandler.EDIT_FIELD_REL + friend.getId());
        var family = tap(user, edit, english ? "👨‍👩‍👧 Family" : "👨‍👩‍👧 Семья");
        tap(user, tap(user, family, "▶️"), english ? "👦 Half-brother (same mum)" : "👦 Брат по маме");
        assertThat(friendService.getFriends(user)).singleElement().satisfies(updated -> {
            assertThat(updated.getId()).isEqualTo(friend.getId());
            assertThat(updated.getRelationship()).isEqualTo(Relationship.MATERNAL_HALF_BROTHER);
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void friendsSectionsSaveTheRightSpouseAndAcquaintance(Lang lang) {
        long user = 86L;
        boolean en = lang == Lang.EN;
        userPreferenceService.setLanguage(user, lang);
        send(user, "/add");
        send(user, "Alex");
        click(user, DatePickerKeyboard.DATE_SKIP_YEAR);
        click(user, DatePickerKeyboard.DATE_MONTH_PREFIX + "4");
        var home = click(user, DatePickerKeyboard.DATE_DAY_PREFIX + "12");
        String friends = en ? "👫 Friends" : "👫 Друзья";
        var family = tap(user, tap(user, home, friends), en ? "👪 Via family" : "👪 Через семью");
        assertThat(friendService.getFriends(user)).isEmpty();
        tap(user, family, en ? "👨 Wife's male friend" : "👨 Друг жены");
        var saved = friendService.getFriends(user).getFirst();
        assertThat(saved.getRelationship()).isEqualTo(Relationship.WIFES_MALE_FRIEND);
        var edit = click(user, EditCallbackHandler.EDIT_FIELD_REL + saved.getId());
        var contacts = tap(user, tap(user, edit, friends), en ? "👋 Acquaintances" : "👋 Знакомые");
        tap(user, contacts, en ? "👋 Acquaintance" : "👋 Знакомый / знакомая");
        assertThat(friendService.getFriends(user)).singleElement().satisfies(f -> {
            assertThat(f.getRelationship()).isEqualTo(Relationship.ACQUAINTANCE);
            assertThat(f.hasYear()).isFalse();
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void customLabelIsPrivateEscapedEditableAndClearedByAPreset(Lang lang) {
        long user = 87L;
        userPreferenceService.setLanguage(user, lang);
        send(user, "/add");
        send(user, "Alex");
        click(user, DatePickerKeyboard.DATE_SKIP_YEAR);
        click(user, DatePickerKeyboard.DATE_MONTH_PREFIX + "4");
        var home = click(user, DatePickerKeyboard.DATE_DAY_PREFIX + "12");
        String custom = lang == Lang.EN ? "✏️ Custom" : "✏️ Своё";
        var prompt = tap(user, home, custom);
        assertThat(prompt.getText()).contains("/cancel");
        for (String invalid : java.util.List.of(" ", "too\nlong", "🚲".repeat(33))) {
            assertThat(commandRouter.route(update(user, invalid)).getText()).isEqualTo(prompt.getText());
            assertThat(friendService.getFriends(user)).isEmpty();
        }
        click(user, "RELATIONSHIP_FRIEND");
        assertThat(friendService.getFriends(user)).isEmpty();
        String label = "A & <B>";
        assertThat(commandRouter.route(update(user, label)).getText()).contains("A &amp; &lt;B&gt;");
        Friend saved = friendService.getFriends(user).getFirst();
        assertThat(saved.getRelationship()).isEqualTo(Relationship.OTHER);
        assertThat(saved.getCustomRelationship()).isEqualTo(label);
        var list = send(user, "/list");
        assertThat(click(user, action(list, "FC:open:")).getText()).contains("✏️ A &amp; &lt;B&gt;");
        assertThat(click(user, action(list, "FD:")).getText()).contains("✏️ A &amp; &lt;B&gt;");
        String edit = EditCallbackHandler.EDIT_FIELD_REL + saved.getId();
        click(user + 1, edit);
        click(user + 1, "EDIT_REL_CUSTOM");
        commandRouter.route(update(user + 1, "Wrong owner"));
        tap(user, click(user, edit), custom);
        commandRouter.route(update(user, "/cancel"));
        assertThat(friendService.getFriends(user).getFirst().getCustomRelationship()).isEqualTo(label);
        tap(user, click(user, edit), custom);
        commandRouter.route(update(user, "🚲".repeat(32)));
        assertThat(friendService.getFriends(user).getFirst().getCustomRelationship()).isEqualTo("🚲".repeat(32));
        click(user, edit);
        click(user, "EDIT_REL_FRIEND");
        assertThat(friendService.getFriends(user)).singleElement().satisfies(f -> {
            assertThat(f.getCustomRelationship()).isNull();
            assertThat(f.getRelationship()).isEqualTo(Relationship.FRIEND);
        });
    }

    private EditMessageText tap(long user, EditMessageText message, String label) {
        var button = message.getReplyMarkup().getKeyboard().stream().flatMap(java.util.List::stream)
                .filter(b -> b.getText().equals(label)).findFirst().orElseThrow();
        var result = callbackQueryHandler.handle(callback(user, button.getCallbackData()));
        assertThat(result.getMessageId()).isEqualTo(message.getMessageId());
        return result;
    }

    @Test
    @DisplayName("/add duplicate name → returns name-exists error containing the name")
    void addDuplicateFriend_returnsError() {
        userPreferenceService.setLanguage(2L, L);
        friendService.addFriend(2L, new Friend("Bob", LocalDate.of(1985, 3, 20)));

        commandRouter.route(update(2L, "/add"));
        var result = commandRouter.route(update(2L, "Bob"));

        assertThat(result.getText()).contains(Messages.get(L, Messages.NAME_EXISTS, "Bob"));
    }

    @Test
    @DisplayName("/remove existing friend → confirms removal, list is empty")
    void removeFriend_confirmsAndListIsEmpty() {
        userPreferenceService.setLanguage(3L, L);
        friendService.addFriend(3L, new Friend("Carol", LocalDate.of(2000, 1, 1)));
        String friendId = friendService.getFriends(3L).getFirst().getId();

        commandRouter.route(update(3L, "/remove"));
        var prompt = click(3L, "REMOVE_" + friendId);
        click(3L, action(prompt.getReplyMarkup(), "CONFIRM_REMOVE_"));

        assertThat(friendService.getFriends(3L)).isEmpty();
    }

    @Test
    @DisplayName("/cancel during /add flow → confirms cancel, no friend saved")
    void cancelDuringAdd_clearsState() {
        userPreferenceService.setLanguage(6L, L);

        commandRouter.route(update(6L, "/add"));
        var result = commandRouter.route(update(6L, "/cancel"));

        assertThat(result.getText()).contains(Messages.get(L, Messages.CANCEL_ACTIVE));
        assertThat(friendService.getFriends(6L)).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void monthFiltersAndCompactStatsRemainScopedToViewer(Lang lang) {
        long owner = 190L;
        long other = 191L;
        for (long user : new long[]{owner, other}) {
            userPreferenceService.setLanguage(user, lang);
            userPreferenceService.setTimezone(user, "Pacific/Kiritimati");
        }
        boolean ru = lang == Lang.RU;
        var today = LocalDate.now(java.time.ZoneId.of("Pacific/Kiritimati"));
        friendService.addFriend(owner, new Friend("Owner", today.minusYears(25), Relationship.DAD));
        friendService.addFriend(other, new Friend("Visitor", today.minusYears(35), Relationship.DAD));
        var month = callbackQueryHandler.handle(callback(owner, "MONTH_CURRENT"));
        assertThat(month.getText()).contains("Owner").doesNotContain("Visitor");
        var menu = tap(owner, month, ru ? "🗂 Фильтры" : "🗂 Filters");
        var checked = tap(owner, menu, ru ? "⬜ Семья" : "⬜ Family");
        var filtered = tap(owner, checked, ru ? "Показать (1)" : "Show (1)");
        assertThat(filtered.getText()).contains("Owner").doesNotContain("Visitor");
        var stats = commandRouter.route(update(owner, "/stats"));
        assertThat(stats.getText()).contains("Owner").doesNotContain("Visitor", "<pre>", "█");
        var relationshipButton = ((InlineKeyboardMarkup) stats.getReplyMarkup()).getKeyboard().get(2).get(1);
        var relationships = callbackQueryHandler.handle(callback(owner, relationshipButton.getCallbackData()));
        assertThat(relationships.getText()).contains(ru ? "Семья: <b>1</b>" : "Family: <b>1</b>");
        var otherResult = callbackQueryHandler.handle(callback(other,
                checked.getReplyMarkup().getKeyboard().stream().flatMap(java.util.List::stream)
                        .filter(b -> b.getText().contains("(1)")).findFirst().orElseThrow().getCallbackData()));
        assertThat(otherResult.getText()).contains("Visitor").doesNotContain("Owner");
        var ageButton = ((InlineKeyboardMarkup) stats.getReplyMarkup()).getKeyboard().getFirst().get(1);
        var ages = callbackQueryHandler.handle(callback(owner, ageButton.getCallbackData()));
        assertThat(ages.getText()).contains(ru ? "Медиана: 25" : "Median: 25");
        assertThat(tap(owner, ages, ru ? "← Назад" : "← Back").getText()).isEqualTo(stats.getText());
        assertThat(friendService.getFriends(owner)).hasSize(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void calendarIsAbsentFromCommandsHelpAndEveryNavigationMenu(Lang lang) {
        long user = 198L;
        userPreferenceService.setLanguage(user, lang);
        friendService.addFriend(user, new Friend("Sample", null, 6, 20));
        assertThat(new com.festiva.bot.BotCommandsProvider().getCommandsForLanguage(lang))
                .noneMatch(c -> c.getCommand().equals("calendar"));
        assertThat(commandRouter.route(update(user, "/menu")).getText()).doesNotContain("/calendar");
        for (String command : new String[]{"/more", "/birthdays", "/thismonth", "/stats", "/list"}) {
            var keyboard = (InlineKeyboardMarkup) commandRouter.route(update(user, command)).getReplyMarkup();
            assertThat(keyboard.getKeyboard()).flatExtracting(row -> row).allSatisfy(button ->
                    assertThat(button.getText()).doesNotContain("Calendar", "Календарь"));
        }
        assertThat(callbackQueryHandler.handle(callback(user, "BV:TODAY")).getText())
                .isEqualTo(Messages.get(lang, Messages.SESSION_EXPIRED));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void keyboardNavigatesInBothLanguagesAndReturnsToTheOwnersTimeline(Lang lang) {
        long user = 813;
        userPreferenceService.setLanguage(user, lang);
        userPreferenceService.setTimezone(user, "UTC");
        var today = LocalDate.now(java.time.ZoneOffset.UTC);
        friendService.addFriend(user, new Friend("Sample", null, today.getMonthValue(), today.getDayOfMonth()));
        String id = "abcdef0123456789abcdef01";
        var prefs = userPreferenceService.holidays(user);
        prefs.personal().put(id, new com.festiva.holiday.HolidaySettings.Personal(
                "custom", "Sample date", today.getMonthValue(), today.getDayOfMonth(), null));
        prefs.enabled().add(id);
        assertThat(userPreferenceService.saveHolidays(user, prefs)).isTrue();
        var home = com.festiva.command.MessageBuilder.mainMenu(lang).getKeyboard();
        var add = send(user, home.getFirst().getFirst().getText());
        assertThat(add.getKeyboard()).hasSize(5);
        var prompt = click(user, action(add, "NAV:birthday"));
        assertThat(click(user, action(prompt.getReplyMarkup(), "NAV:add")).getReplyMarkup()).isEqualTo(add);
        assertThat(userStateService.getState(user)).isEqualTo(com.festiva.state.BotState.IDLE);
        var events = send(user, home.getFirst().getLast().getText());
        assertThat(events.getKeyboard()).hasSize(8);
        var calendar = click(user, action(events, "H:home"));
        assertThat(click(user, action(calendar.getReplyMarkup(), "NAV:events")).getReplyMarkup()).isEqualTo(events);
        var list = send(user, home.get(1).getFirst().getText());
        assertThat(action(list, "MORE_SEARCH")).isEqualTo("MORE_SEARCH");
        var upcoming = send(user, home.get(1).getLast().getText());
        var timeline = click(user, action(upcoming, "UP:0:all:")).getReplyMarkup();
        for (var prefix : java.util.List.of("FC:open:", "H:view:")) {
            String target = action(timeline, prefix);
            var detail = click(user, target);
            assertThat(detail.getText()).contains("Sample");
            assertThat(click(user, action(detail.getReplyMarkup(), "UP:0:all:")).getReplyMarkup()).isEqualTo(timeline);
            assertThat(click(user + 1, target).getText()).doesNotContain("Sample");
        }
        var settings = send(user, home.getLast().getFirst().getText());
        assertThat(settings.getKeyboard()).hasSize(7);
        var hours = click(user, action(settings, "NAV:hour")).getReplyMarkup();
        assertThat(hours.getKeyboard()).flatExtracting(row -> row).hasSize(25);
        assertThat(click(user, action(hours, "MORE_SETTINGS")).getReplyMarkup()).isEqualTo(settings);
        var more = send(user, home.getLast().getLast().getText());
        assertThat(more.getKeyboard()).hasSize(5);
        assertThat(click(user, action(more, "NAV:home")).getReplyMarkup().getKeyboard()).hasSize(3);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void typedBirthdayCanBeCorrectedBeforeSavingAndTheCardShowsEffectiveSettings(Lang lang) {
        long user = 920 + lang.ordinal();
        userPreferenceService.setLanguage(user, lang);
        userPreferenceService.setReminderMask(user, 1);
        send(user, "/add");
        send(user, "Alex & Taylor");
        for (String bad : java.util.List.of("31.02", "29.02.1900", "03.09.9999")) {
            var error = commandRouter.route(update(user, bad));
            assertThat(action((InlineKeyboardMarkup) error.getReplyMarkup(), "DATE_YEAR_")).isNotBlank();
            assertThat(friendService.getFriends(user)).isEmpty();
        }
        var choices = commandRouter.route(update(user, "29.02"));
        assertThat(choices.getText()).contains("Alex &amp; Taylor", "29");
        var previous = click(user, action((InlineKeyboardMarkup) choices.getReplyMarkup(), "ADD_DATE_BACK"));
        assertThat(action(previous.getReplyMarkup(), "DATE_YEAR_")).isNotBlank();
        var again = send(user, "15.03.1995");
        var group = click(user, action(again, "RELATIONSHIP_NAV:FRIENDS:1"));
        assertThat(group.getText()).contains("Alex &amp; Taylor", "1995");
        again = group.getReplyMarkup();
        var added = click(user, action(again, "RELATIONSHIP_BEST_FRIEND"));
        var friend = friendService.getFriends(user).getFirst();
        assertThat(friend.getBirthDate()).isEqualTo(LocalDate.of(1995, 3, 15));
        var list = send(user, "/list");
        var buttons = list.getKeyboard();
        assertThat(buttons.getFirst().getFirst().getText()).contains("Alex & Taylor")
                .endsWith(friend.nextBirthday(LocalDate.now(java.time.ZoneOffset.UTC)).equals(LocalDate.now(java.time.ZoneOffset.UTC)) ? "🎂" : "🌟");
        assertThat(buttons.get(1).getFirst().getCallbackData()).startsWith("FD:");
        var open = action(added.getReplyMarkup(), "FC:open:");
        var card = click(user, open);
        assertThat(card.getText()).contains(Messages.get(lang, "interval_TODAY").toLowerCase(lang.locale()))
                .doesNotContain(Messages.get(lang, "interval_WEEK").toLowerCase(lang.locale()));
        assertThat(card.getReplyMarkup().getKeyboard()).hasSize(2);
        friendService.updateIntervals(user, friend.getId(), 4);
        assertThat(click(user, open).getText()).contains(Messages.get(lang, "interval_WEEK").toLowerCase(lang.locale()));
        friendService.setNotifications(friend.getId(), user, false);
        assertThat(click(user, open).getText()).contains(Messages.get(lang, "muted"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void searchCityOnlyChangesPreferencesOnSelection(Lang lang) {
        long user = 940 + lang.ordinal();
        userPreferenceService.setLanguage(user, lang);
        userPreferenceService.setTimezone(user, "UTC");
        var regions = click(user, "NAV:zone");
        click(user, action(regions.getReplyMarkup(), "NAV:city"));
        var matches = send(user, lang == Lang.RU ? "Тольятти" : "Togliatti");
        assertThat(userPreferenceService.getTimezone(user)).isEqualTo("UTC");
        var confirmed = click(user, action(matches, "SETTINGS_TZ_Europe/Samara"));
        assertThat(confirmed.getText()).contains("09:00", lang == Lang.RU ? "Самара" : "Samara");
        assertThat(userPreferenceService.getTimezone(user)).isEqualTo("Europe/Samara");
    }

    private String action(InlineKeyboardMarkup markup, String prefix) {
        return markup.getKeyboard().stream().flatMap(java.util.List::stream)
                .map(b -> b.getCallbackData()).filter(d -> d != null && d.startsWith(prefix)).findFirst().orElseThrow();
    }

    private EditMessageText click(long user, String data) {
        assertThat(data.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSizeBetween(1, 64);
        return callbackQueryHandler.handle(callback(user, data));
    }

    private InlineKeyboardMarkup send(long user, String text) {
        return (InlineKeyboardMarkup) commandRouter.route(update(user, text)).getReplyMarkup();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void quickPreviewIsSingleUseScopedAndEditableAndCardsSupportPrivateNotesAndUsername(Lang lang) {
        long user = 801;
        userPreferenceService.setLanguage(user, lang);
        var old = send(user, "/add Test 14.12.1995 friend");
        String save = action(old, "QA:save:");
        assertThat(friendService.getFriends(user)).isEmpty();
        click(user + 1, save);
        click(user, action(old, "QA:edit:"));
        var preview = send(user, "A & B 14.12.1995 подруга детства");
        click(user, save);
        assertThat(friendService.getFriends(user)).isEmpty();
        var done = click(user, action(preview, "QA:save:"));
        click(user, action(preview, "QA:save:"));
        assertThat(friendService.getFriends(user)).hasSize(1);
        var friend = friendService.getFriends(user).getFirst();
        assertThat(friend.getRelationship()).isEqualTo(Relationship.CHILDHOOD_FRIEND);
        assertThat(friend.getBirthDate()).isEqualTo(LocalDate.of(1995, 12, 14));
        String open = action(done.getReplyMarkup(), "FC:open:");
        assertThat(click(user + 1, open).getText()).doesNotContain("A &amp; B");
        var card = click(user, open);
        assertThat(card.getText()).contains("A &amp; B").doesNotContain("A & B");
        assertThat(card.getReplyMarkup().getKeyboard().stream().flatMap(java.util.List::stream).toList())
                .noneMatch(b -> b.getCallbackData().startsWith("FC:note:") || b.getCallbackData().startsWith("REMOVE_"));
        String note = action(click(user, action(card.getReplyMarkup(), "FC:edit:")).getReplyMarkup(), "FC:note:");
        click(user, note);
        assertThat(commandRouter.route(update(user, "x".repeat(501))).getText()).contains("500");
        var saved = commandRouter.route(update(user, "<secret> & private"));
        assertThat(saved.getText()).doesNotContain("secret");
        assertThat(click(user + 1, note).getText()).doesNotContain("secret");
        var shown = click(user, note);
        assertThat(shown.getText()).contains("&lt;secret&gt; &amp; private");
        var edit = click(user, action(card.getReplyMarkup(), "FC:edit:"));
        click(user, action(edit.getReplyMarkup(), "FC:user:"));
        assertThat(commandRouter.route(update(user, "@bad/name")).getText()).contains("/cancel");
        var linked = send(user, "@example_user");
        assertThat(linked.getKeyboard().getFirst().getFirst().getUrl()).isEqualTo("https://t.me/example_user");
        click(user, action(shown.getReplyMarkup(), "FC:erase:"));
        assertThat(friendService.getFriends(user).getFirst().getNote()).isNull();
        assertThat(friendService.getFriends(user).getFirst().getTelegramUsername()).isEqualTo("example_user");
    }

    @Test
    void rejectsInvalidQuickInputAndAllowsLeapDayWithoutYear() {
        long user = 802;
        for (String bad : java.util.List.of("Example 29.02.2001", "Example 01.01.9999", "Example 12.02 unknown",
                "Example 01/02/03", "Example 01.02.03")) {
            assertThat(commandRouter.route(update(user, "/add " + bad)).getText()).contains("Check the date");
        }
        var preview = send(user, "/add Example 29 February");
        click(user, action(preview, "QA:cancel:"));
        click(user, action(preview, "QA:save:"));
        assertThat(friendService.getFriends(user)).isEmpty();
        click(user, action(send(user, "/add Example 29 февраля"), "QA:save:"));
        var friend = friendService.getFriends(user).getFirst();
        assertThat(friend.getBirthYear()).isNull();
        assertThat(friend.getBirthMonthDay()).isEqualTo(java.time.MonthDay.of(2, 29));
    }

    @Test
    void namesakesRemainDistinctOnSearchEditAndDeletionEvenAfterFirstIsRemoved() {
        long user = 803;
        friendService.addFriend(user, new Friend("Test", 1990, 2, 3));
        send(user, "/add");
        send(user, "TEST");
        click(user, DatePickerKeyboard.DATE_SKIP_YEAR);
        click(user, DatePickerKeyboard.DATE_MONTH_PREFIX + "4");
        click(user, DatePickerKeyboard.DATE_DAY_PREFIX + "15");
        click(user, "RELATIONSHIP_FRIEND");
        var all = friendService.getFriendsSortedByDayMonth(user);
        assertThat(all).hasSize(2);
        var second = all.getLast();
        friendService.updateFriendNameById(second.getId(), user, "Test");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> friendService.updateFriendDateById(
                second.getId(), user, null, 2, 3)).isInstanceOf(IllegalArgumentException.class);
        send(user, "/search");
        var results = send(user, "test");
        assertThat(results.getKeyboard().getFirst().getFirst().getText()).contains("03.02.1990");
        var open = results.getKeyboard().get(1).getFirst();
        assertThat(open.getText()).contains("15.04");
        var card = click(user, open.getCallbackData());
        assertThat(card.getText()).contains("April").doesNotContain("1990", "Turns");
        assertThat(click(user, action(card.getReplyMarkup(), "SEARCH_PAGE_")).getReplyMarkup()).isEqualTo(results);
        var confirm = click(user, "REMOVE_" + all.getFirst().getId());
        assertThat(confirm.getText()).contains("1990");
        click(user, action(confirm.getReplyMarkup(), "CONFIRM_REMOVE_"));
        assertThat(friendService.friendExists(user, "test")).isTrue();
        assertThat(friendService.getFriends(user)).singleElement().extracting(Friend::getId).isEqualTo(second.getId());
        var dup = click(user, action(send(user, "/add test 15.04.2000"), "QA:save:"));
        assertThat(dup.getText()).contains("already saved");
        assertThat(friendService.getFriends(user)).hasSize(1);
    }

    @Test
    void multiSelectOnlySavesOnConfirmAndKeepsSettingsAndFilteredPage() {
        long user = 804;
        userPreferenceService.setTimezone(user, "Asia/Kathmandu");
        userPreferenceService.setNotifyHour(user, 13);
        var settings = send(user, "/settings");
        var alerts = click(user, action(settings, "NAV:alerts"));
        var global = click(user, action(alerts.getReplyMarkup(), "FC:times:"));
        var draft = tap(user, global, "3 days before");
        assertThat(userPreferenceService.reminderMask(user)).isNull();
        tap(user, draft, "✅ Save");
        assertThat(userPreferenceService.reminderMask(user)).isEqualTo(15);
        assertThat(userPreferenceService.getNotifyHour(user)).isEqualTo(13);
        assertThat(userPreferenceService.getTimezone(user)).isEqualTo("Asia/Kathmandu");
        for (int i = 0; i < 11; i++)
            friendService.addFriend(user, new Friend("Item" + i, null, 12, i + 1, Relationship.DAD));
        String origin = "BV:LIST:NAME:2:2";
        var page = click(user, origin);
        assertThat(page.getText()).contains("3 / 3").doesNotContain("Item");
        var details = tap(user, page, "📋 Details");
        assertThat(details.getText()).contains("Item9").doesNotContain("Item1");
        assertThat(tap(user, details, "← Back").getReplyMarkup()).isEqualTo(page.getReplyMarkup());
        var card = click(user, action(page.getReplyMarkup(), "FC:open:"));
        assertThat(card.getText()).contains("Item9");
        assertThat(tap(user, card, "← Back").getReplyMarkup()).isEqualTo(page.getReplyMarkup());
        var personal = tap(user, card, "🔔 Reminders");
        var custom = tap(user, personal, "✅ 7 days before");
        String save = action(custom.getReplyMarkup(), "FC:s");
        click(user + 1, save);
        assertThat(friendService.getFriends(user)).allMatch(f -> f.getReminderMask() == null);
        click(user, save);
        assertThat(friendService.getFriends(user)).filteredOn(f -> f.getReminderMask() != null)
                .singleElement().satisfies(f -> assertThat(f.getReminderMask()).isEqualTo(11));
        assertThat(userPreferenceService.reminderMask(user)).isEqualTo(15);
        tap(user, personal, "↩ Use defaults");
        assertThat(friendService.getFriends(user)).allMatch(f -> f.getReminderMask() == null);
        for (String bad : java.util.List.of("FC:s0:-:MORE_SETTINGS", "FC:s65:-:MORE_SETTINGS",
                "FC:reset:-:MORE_SETTINGS", "FC:open:abc:CONFIRM_REMOVE_xyz", "FC:open:", "FC:open:abc:BV:LIST")) {
            assertThat(click(user, bad).getText()).isEqualTo(Messages.get(Lang.EN, Messages.SESSION_EXPIRED));
        }
    }

    @Test
    void upcomingButtonsOpenTheRightCardAndDetailsWithoutLosingTheSelectedRange() {
        long user = 805;
        var today = LocalDate.now(java.time.ZoneOffset.UTC);
        friendService.addFriend(user, new Friend("Test", null, today.getMonthValue(), today.getDayOfMonth()));
        var page = click(user, "UPCOMING_DAYS_7");
        var card = click(user, action(page.getReplyMarkup(), "FC:open:"));
        assertThat(card.getText()).contains("Test", "Today");
        assertThat(tap(user, card, "← Back").getReplyMarkup()).isEqualTo(page.getReplyMarkup());
        var detail = tap(user, page, "📋 Details");
        assertThat(detail.getText()).contains("Test");
        assertThat(tap(user, detail, "← Back").getReplyMarkup()).isEqualTo(page.getReplyMarkup());
    }

    private Update update(long userId, String text) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);

        Message message = mock(Message.class);
        when(message.getFrom()).thenReturn(user);
        when(message.getChatId()).thenReturn(userId);
        when(message.getText()).thenReturn(text);
        when(message.hasText()).thenReturn(true);

        Update update = mock(Update.class);
        when(update.hasMessage()).thenReturn(true);
        when(update.getMessage()).thenReturn(message);
        return update;
    }

    private CallbackQuery callback(long userId, String data) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);

        MaybeInaccessibleMessage message = mock(MaybeInaccessibleMessage.class);
        when(message.getChatId()).thenReturn(userId);
        when(message.getMessageId()).thenReturn(1);

        CallbackQuery cq = mock(CallbackQuery.class);
        when(cq.getFrom()).thenReturn(user);
        when(cq.getData()).thenReturn(data);
        when(cq.getMessage()).thenReturn(message);
        return cq;
    }

    @Test
    void accountDeletionRequiresTheCurrentOwnersSingleUsePrompt() {
        long user = 880;
        friendService.addFriend(user, new Friend("Fixture", null, 6, 1));
        friendService.addFriend(user + 1, new Friend("Other", null, 6, 1));
        String yes = "CONFIRM_DELETE_ACCOUNT";
        var old = send(user, "/deleteaccount");
        String stale = action(old, yes);
        click(user, action(old, "CANCEL_DELETE_ACCOUNT"));
        click(user, stale);
        click(user, yes);
        String current = action(send(user, "/deleteaccount"), yes);
        click(user, stale);
        click(user + 1, current);
        assertThat(friendService.getFriends(user)).hasSize(1);
        assertThat(friendService.getFriends(user + 1)).hasSize(1);
        click(user, current);
        assertThat(friendService.getFriends(user)).isEmpty();
        friendService.addFriend(user, new Friend("New", null, 7, 1));
        click(user, current);
        assertThat(friendService.getFriends(user)).hasSize(1);
    }

    @Test
    void cancelledRemovalCannotDeleteANewSelectionOrInterruptAnotherFlow() {
        long user = 881;
        friendService.addFriend(user, new Friend("Fixture", null, 6, 1));
        String id = friendService.getFriends(user).getFirst().getId();
        var prompt = click(user, "REMOVE_" + id).getReplyMarkup();
        String stale = action(prompt, "CONFIRM_REMOVE_");
        click(user, action(prompt, "CANCEL_REMOVE"));
        click(user, stale);
        var current = click(user, "REMOVE_" + id).getReplyMarkup();
        click(user, stale);
        assertThat(friendService.getFriends(user)).hasSize(1);
        commandRouter.route(update(user, "/search"));
        click(user, action(current, "CONFIRM_REMOVE_"));
        assertThat(userStateService.getState(user)).isEqualTo(com.festiva.state.BotState.WAITING_FOR_SEARCH);
        assertThat(friendService.getFriends(user)).hasSize(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void enablingFromTwoReminderScreensCannotToggleRemindersBackOff(Lang lang) {
        long user = 1070 + lang.ordinal();
        userPreferenceService.setLanguage(user, lang);
        send(user, "/add");
        send(user, "Test");
        var added = click(user, action(send(user, "15.03"), "RELATIONSHIP_SKIP"));
        var card = click(user, action(added.getReplyMarkup(), "FC:open:"));
        var edit = click(user, action(card.getReplyMarkup(), "FC:edit:"));
        String disable = action(edit.getReplyMarkup(), "EDIT_FIELD_NOTIFY_");
        click(user, disable);
        assertThat(friendService.getFriends(user).getFirst().isNotifyEnabled()).isFalse();
        var reminders = click(user, action(card.getReplyMarkup(), "FC:times:"));
        var enable = action(reminders.getReplyMarkup(), "EDIT_FIELD_NOTIFY_");
        click(user + 10, enable);
        assertThat(friendService.getFriends(user).getFirst().isNotifyEnabled()).isFalse();
        click(user, enable);
        click(user, enable);
        assertThat(friendService.getFriends(user).getFirst().isNotifyEnabled()).isTrue();
        click(user, disable);
        click(user, disable);
        assertThat(friendService.getFriends(user).getFirst().isNotifyEnabled()).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void missingEditTargetExpiresWithoutSuccessOrRecreation(Lang lang) {
        long user = 55;
        userPreferenceService.setLanguage(user, lang);
        for (String field : java.util.List.of(EditCallbackHandler.EDIT_FIELD_DATE, EditCallbackHandler.EDIT_FIELD_NAME)) {
            var friend = new Friend("Fixture", null, 1, 1);
            friendService.addFriend(user, friend);
            click(user, field + friend.getId());
            friendService.deleteFriendById(friend.getId(), user);

            String input = field.equals(EditCallbackHandler.EDIT_FIELD_DATE) ? "12.03" : "Changed";
            var result = commandRouter.route(update(user, input));
            assertThat(result.getText()).contains(Messages.get(lang, Messages.SESSION_EXPIRED));
            assertThat(userStateService.getState(user)).isEqualTo(com.festiva.state.BotState.IDLE);
            assertThat(friendService.getFriends(user)).isEmpty();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Lang.class)
    void rejectedNamesDoNotAdvanceAnAddOrOverwriteAnEdit(Lang lang) {
        long user = 56;
        userPreferenceService.setLanguage(user, lang);
        send(user, "/add");
        String invalid = "Fixture\0hidden";
        assertThat(commandRouter.route(update(user, invalid)).getText())
                .contains(Messages.get(lang, Messages.NAME_EMPTY));
        assertThat(friendService.getFriends(user)).isEmpty();
        commandRouter.route(update(user, "/cancel"));
        assertThat(userStateService.getState(user)).isEqualTo(com.festiva.state.BotState.IDLE);

        var friend = new Friend("Original", null, 1, 1);
        friendService.addFriend(user, friend);
        click(user, EditCallbackHandler.EDIT_FIELD_NAME + friend.getId());
        assertThat(commandRouter.route(update(user, invalid)).getText())
                .contains(Messages.get(lang, Messages.NAME_EMPTY));
        assertThat(friendService.getFriends(user)).singleElement().extracting(Friend::getName).isEqualTo("Original");
        assertThat(commandRouter.route(update(user, "Corrected")).getText())
                .contains(Messages.get(lang, Messages.EDIT_NAME_DONE, "Corrected"));
    }
}
