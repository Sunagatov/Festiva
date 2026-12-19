package com.festiva.command.handler;

import com.festiva.command.Navigation;
import com.festiva.command.MessageBuilder;
import com.festiva.command.StatefulCommandHandler;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.handler.FriendCards;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.BotState;
import com.festiva.state.UserStateService;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import com.festiva.util.HtmlEscaper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class SearchCommandHandler implements StatefulCommandHandler {

    public static final String SEARCH_PAGE_PREFIX = "SEARCH_PAGE_";
    private static final int PAGE_SIZE = 10;

    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final UserDateService userDateService;

    @Override
    public String command() { return "/search"; }

    @Override
    public Set<BotState> handledStates() { return Set.of(BotState.WAITING_FOR_SEARCH); }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        userStateService.setState(userId, BotState.WAITING_FOR_SEARCH);
        Lang lang = userPreferenceService.getLanguage(userId);
        return MessageBuilder.html(chatId, Messages.get(lang, Messages.SEARCH_PROMPT), Navigation.backMarkup(lang, "NAV:list"));
    }

    @Override
    public SendMessage handleState(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        String rawQuery = update.getMessage().getText().trim();

        if (rawQuery.isBlank()) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.SEARCH_PROMPT), Navigation.backMarkup(lang, "NAV:list"));
        }
        if (rawQuery.length() > 100) {
            return MessageBuilder.html(chatId, Messages.get(lang, Messages.SEARCH_TOO_LONG), Navigation.backMarkup(lang, "NAV:list"));
        }
        List<Friend> matches = findMatches(userId, rawQuery);
        if (!matches.isEmpty()) {
            userStateService.clearState(userId);
            userStateService.setLastSearchQuery(userId, rawQuery);
        }
        View view = render(userId, lang, rawQuery, 0, false, matches);
        return MessageBuilder.html(chatId, view.text(), view.markup());
    }

    public View view(long userId, Lang lang, String rawQuery, int requestedPage) {
        return view(userId, lang, rawQuery, requestedPage, false);
    }

    public View view(long userId, Lang lang, String rawQuery, int requestedPage, boolean detailed) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        return render(userId, lang, rawQuery, requestedPage, detailed, findMatches(userId, rawQuery));
    }

    private View render(long userId, Lang lang, String rawQuery, int requestedPage, boolean detailed, List<Friend> matches) {
        if (matches.isEmpty()) {
            return new View(Messages.get(lang, Messages.SEARCH_NONE, HtmlEscaper.escape(rawQuery)),
                    Navigation.backMarkup(lang, "NAV:list"));
        }

        int totalPages = Math.ceilDiv(matches.size(), PAGE_SIZE);
        int page = Math.max(0, Math.min(requestedPage, totalPages - 1));
        int from = page * PAGE_SIZE;
        List<Friend> pageMatches = matches.subList(from, Math.min(from + PAGE_SIZE, matches.size()));
        String header = Messages.get(lang, Messages.SEARCH_RESULTS, HtmlEscaper.escape(rawQuery));
        String origin = SEARCH_PAGE_PREFIX + page;
        InlineKeyboardMarkup controls = detailed ? FriendCards.back(origin, lang) : MessageBuilder.withPagination(
                MessageBuilder.searchResultsMarkup(lang), SEARCH_PAGE_PREFIX, page, totalPages);
        if (!detailed && FriendCards.interactive(pageMatches)) {
            String title = FriendCards.headline(header + "\n" + Messages.get(lang, "pick_card"), lang, page, totalPages);
            return new View(title, FriendCards.overview(controls, pageMatches, origin, lang));
        }
        LocalDate today = userDateService.todayFor(userId);
        StringBuilder text = new StringBuilder(header).append("\n\n");
        pageMatches.forEach(f -> FriendCards.appendDetails(text, f, today, lang));
        if (totalPages > 1) text.append(Messages.get(lang, Messages.LIST_PAGE, page + 1, totalPages));
        text.append(Messages.get(lang, Messages.SEARCH_RESULTS_HINT));
        return new View(text.toString(), controls);
    }

    private List<Friend> findMatches(long userId, String query) {
        String normalized = Friend.normalizeName(query);
        return friendService.getFriendsSortedByDayMonth(userId).stream()
                .filter(friend -> Friend.normalizeName(friend.getName()).contains(normalized))
                .toList();
    }

    public record View(String text, InlineKeyboardMarkup markup) {}
}
