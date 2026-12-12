package com.festiva.command.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.CommandHandler;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.entity.RelationshipGroup;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.api.FriendService;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import com.festiva.state.UserStateService;
import com.festiva.util.HtmlEscaper;
import com.festiva.user.api.UserDateService;
import com.festiva.user.api.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.StringJoiner;

@Component
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class StatsCommandHandler implements CommandHandler {

    public static final String PREFIX = "STATS:";
    private final FriendService friendService;
    private final UserStateService userStateService;
    private final UserPreferenceService userPreferenceService;
    private final UserDateService userDateService;

    @Override
    public String command() { return "/stats"; }

    @Override
    public SendMessage handle(Update update) {
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();
        Lang lang = userPreferenceService.getLanguage(userId);
        List<Friend> friends = friendService.getFriends(userId);
        LocalDate today = userDateService.todayFor(userId);

        int total = friends.size();
        int thisMonth = (int) friends.stream()
                .filter(f -> f.getBirthMonthDay().getMonthValue() == today.getMonthValue())
                .count();
        StringJoiner text = new StringJoiner("\n");
        text.add(Messages.get(lang, Messages.STATS_HEADER));
        text.add(Messages.get(lang, Messages.STATS_FRIENDS, total));
        text.add(formatNextBirthday(friends, today, lang));
        text.add(Messages.get(lang, Messages.STATS_THIS_MONTH, thisMonth));
        return MessageBuilder.html(chatId, text.toString(), MessageBuilder.statsMarkup(lang));
    }

    public CallbackResult details(String data, long userId, Lang lang) {
        List<Friend> friends = friendService.getFriends(userId);
        String text = switch (data) {
            case PREFIX + "REL" -> relationships(friends, lang);
            case PREFIX + "MONTHS" -> Messages.get(lang, Messages.STATS_MONTHS) + "\n" + months(friends, lang);
            case PREFIX + "AGES" -> Messages.get(lang, Messages.STATS_AGES) + "\n"
                    + ages(friends, userDateService.todayFor(userId), lang);
            case PREFIX + "ZODIAC" -> Messages.get(lang, Messages.STATS_ZODIAC) + "\n" + zodiac(friends, lang);
            default -> Messages.get(lang, Messages.SESSION_EXPIRED);
        };
        return new CallbackResult(text, MessageBuilder.backToStatsMarkup(lang));
    }

    private String relationships(List<Friend> friends, Lang lang) {
        if (friends.isEmpty()) return Messages.get(lang, Messages.FRIENDS_EMPTY);
        var counts = new EnumMap<RelationshipGroup, Integer>(RelationshipGroup.class);
        friends.forEach(f -> counts.merge(RelationshipGroup.of(f.getRelationship()), 1, Integer::sum));
        var text = new StringJoiner("\n");
        text.add("<b>" + Messages.get(lang, Messages.STATS_REL) + "</b>");
        counts.forEach((group, count) -> text.add(countLine(group.label(lang), count)));
        return text.toString();
    }

    private String months(List<Friend> friends, Lang lang) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (var month : Month.values()) {
            String name = month.getDisplayName(TextStyle.FULL_STANDALONE, lang.locale());
            counts.put(Character.toUpperCase(name.charAt(0)) + name.substring(1),
                    (int) friends.stream().filter(f -> f.getBirthMonth() == month.getValue()).count());
        }
        return countLines(counts);
    }

    private String zodiac(List<Friend> friends, Lang lang) {
        String[] names = Messages.get(lang, Messages.STATS_ZODIAC_NAMES).split(",");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            String sign = Friend.zodiacForMonthStart(i + 1);
            counts.put(sign + " " + names[i], (int) friends.stream().filter(f -> sign.equals(f.getZodiac())).count());
        }
        return countLines(counts);
    }

    private String ages(List<Friend> friends, LocalDate today, Lang lang) {
        var people = friends.stream().filter(f -> f.getRelationship() != Relationship.PET).toList();
        int[] ages = people.stream().filter(Friend::hasYear).mapToInt(f -> f.getAge(today)).sorted().toArray();
        int n = ages.length;
        var text = new StringJoiner("\n");
        text.add(Messages.get(lang, Messages.STATS_AGE_NOTE, people.size() - n));
        if (n == 0) return text.add(Messages.get(lang, Messages.STATS_NO_AGE)).toString();
        double average = java.util.Arrays.stream(ages).average().orElseThrow();
        double median = (ages[(n - 1) / 2] + (double) ages[n / 2]) / 2;
        var format = java.text.NumberFormat.getNumberInstance(lang.locale());
        format.setMaximumFractionDigits(1);
        text.add(Messages.get(lang, Messages.STATS_AGE_SUMMARY, format.format(average),
                format.format(median), ages[0], ages[n - 1]));
        Map<String, Integer> counts = new LinkedHashMap<>();
        int lower = 0;
        for (int upper : new int[]{17, 24, 34, 44, 59, Integer.MAX_VALUE}) {
            int count = 0;
            for (int age : ages) if (age >= lower && age <= upper) count++;
            counts.put(upper == Integer.MAX_VALUE ? "60+" : lower + "–" + upper, count);
            if (upper < Integer.MAX_VALUE) lower = upper + 1;
        }
        return text.add(countLines(counts)).toString();
    }

    private String countLines(Map<String, Integer> counts) {
        var text = new StringJoiner("\n");
        counts.forEach((label, count) -> text.add(countLine(label, count)));
        return text.toString();
    }

    private String countLine(String label, int count) {
        return HtmlEscaper.escape(label) + ": <b>" + count + "</b>";
    }

    private String formatNextBirthday(List<Friend> friends, LocalDate today, Lang lang) {
        record Entry(Friend friend, long days) {}
        return friends.stream()
                .map(f -> new Entry(f, ChronoUnit.DAYS.between(today, f.nextBirthday(today))))
                .min(Comparator.comparingLong(Entry::days))
                .map(e -> {
                    String name = HtmlEscaper.escape(e.friend().getName());
                    if (e.days() == 0) return Messages.get(lang, Messages.STATS_NEXT_TODAY, name);
                    if (e.days() == 1) return Messages.get(lang, Messages.STATS_NEXT_TOMORROW, name);
                    return Messages.get(lang, Messages.STATS_NEXT_IN_DAYS, name, e.days(), dayUnit(lang, e.days()));
                })
                .orElse(Messages.get(lang, Messages.STATS_NEXT_NONE));
    }

    private String dayUnit(Lang lang, long days) {
        long last = days % 10;
        if (days % 100 < 11 || days % 100 > 14) {
            if (last == 1) return Messages.get(lang, Messages.STATS_DAY_ONE);
            if (last >= 2 && last <= 4) return Messages.get(lang, Messages.STATS_DAY_FEW);
        }
        return Messages.get(lang, Messages.STATS_DAY_MANY);
    }
}
