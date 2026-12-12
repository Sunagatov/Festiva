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
        int jubilees = (int) friends.stream()
                .filter(f -> JubileeCommandHandler.isMilestone(f, today))
                .count();
        String nextBirthday = formatNextBirthday(friends, today, lang);

        StringJoiner text = new StringJoiner("\n");
        text.add(Messages.get(lang, Messages.STATS_HEADER));
        text.add("");
        text.add(Messages.get(lang, Messages.STATS_FRIENDS, total));
        text.add(nextBirthday);
        text.add(Messages.get(lang, Messages.STATS_THIS_MONTH, thisMonth, progressBar(thisMonth, total)));
        long thisYear = friends.stream().filter(Friend::hasYear)
                .mapToInt(f -> today.getYear() - f.getBirthYear())
                .filter(age -> age > 0 && age % FriendService.JUBILEE_INTERVAL == 0).count();
        text.add(Messages.get(lang, Messages.STATS_YEAR, thisYear));
        text.add(Messages.get(lang, Messages.STATS_JUBILEES, jubilees));
        long enabled = friends.stream().filter(Friend::isNotifyEnabled).count();
        text.add(Messages.get(lang, Messages.STATS_NOTIFY, enabled, total - enabled));
        text.add(Messages.get(lang, Messages.STATS_MISSING, friends.stream().filter(f -> !f.hasYear()).count()));
        if (!friends.isEmpty()) {
            var groups = new EnumMap<RelationshipGroup, Integer>(RelationshipGroup.class);
            friends.forEach(f -> groups.merge(RelationshipGroup.of(f.getRelationship()), 1, Integer::sum));
            Map<String, Integer> counts = new LinkedHashMap<>();
            groups.forEach((group, totalInGroup) -> counts.put(group.shortLabel(lang), totalInGroup));
            text.add("").add("<b>" + Messages.get(lang, Messages.STATS_REL) + "</b>").add(chart(counts));
        }
        return MessageBuilder.html(chatId, text.toString(), MessageBuilder.statsMarkup(lang));
    }

    public CallbackResult details(String data, long userId, Lang lang) {
        List<Friend> friends = friendService.getFriends(userId);
        String text = switch (data) {
            case PREFIX + "MONTHS" -> Messages.get(lang, Messages.STATS_MONTHS) + "\n" + months(friends, lang);
            case PREFIX + "AGES" -> Messages.get(lang, Messages.STATS_AGES) + "\n"
                    + ages(friends, userDateService.todayFor(userId), lang);
            case PREFIX + "ZODIAC" -> Messages.get(lang, Messages.STATS_ZODIAC) + "\n" + zodiac(friends, lang);
            default -> Messages.get(lang, Messages.SESSION_EXPIRED);
        };
        return new CallbackResult(text, MessageBuilder.backToStatsMarkup(lang));
    }

    private String months(List<Friend> friends, Lang lang) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (var month : Month.values()) {
            String name = month.getDisplayName(TextStyle.FULL_STANDALONE, lang.locale());
            counts.put(Character.toUpperCase(name.charAt(0)) + name.substring(1),
                    (int) friends.stream().filter(f -> f.getBirthMonth() == month.getValue()).count());
        }
        return chart(counts);
    }

    private String zodiac(List<Friend> friends, Lang lang) {
        String[] names = Messages.get(lang, Messages.STATS_ZODIAC_NAMES).split(",");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            String sign = Friend.zodiacForMonthStart(i + 1);
            counts.put(names[i], (int) friends.stream().filter(f -> sign.equals(f.getZodiac())).count());
        }
        return chart(counts);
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
        return text.add(chart(counts)).toString();
    }

    private String chart(Map<String, Integer> counts) {
        int peak = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int width = counts.keySet().stream().mapToInt(String::length).max().orElse(1);
        var text = new StringJoiner("\n", "<pre>", "</pre>");
        counts.forEach((label, count) -> {
            int filled = count == 0 ? 0 : Math.max(1, Math.round(6f * count / peak));
            text.add(HtmlEscaper.escape(String.format(java.util.Locale.ROOT, "%-" + width + "s %-6s %3d", label, "█".repeat(filled), count)));
        });
        return text.toString();
    }

    private String formatNextBirthday(List<Friend> friends, LocalDate today, Lang lang) {
        record Entry(Friend friend, long days) {}
        return friends.stream()
                .map(f -> new Entry(f, ChronoUnit.DAYS.between(today, f.nextBirthday(today))))
                .min(Comparator.comparingLong(Entry::days))
                .map(e -> {
                    String name = HtmlEscaper.escape(e.friend().getName());
                    return e.days() == 0
                            ? Messages.get(lang, Messages.STATS_NEXT_TODAY, name)
                            : Messages.get(lang, Messages.STATS_NEXT_IN_DAYS, name, e.days());
                })
                .orElse(Messages.get(lang, Messages.STATS_NEXT_NONE));
    }

    private String progressBar(int count, int total) {
        int filled = total == 0 ? 0 : (int) Math.round((double) count / total * 10);
        filled = Math.clamp(filled, 0, 10);
        return "█".repeat(filled) + "░".repeat(10 - filled);
    }
}
