package com.festiva.friend.handler;

import com.festiva.bot.CallbackResult;
import com.festiva.command.MessageBuilder;
import com.festiva.friend.entity.Friend;
import com.festiva.i18n.Lang;
import com.festiva.i18n.Messages;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.ArrayList;
import java.util.List;

import static com.festiva.command.handler.BirthdayView.button;

public enum FriendPicker {
    EDIT(EditCallbackHandler.EDIT_PREFIX, Messages.EDIT_SELECT),
    REMOVE("REMOVE_", Messages.SELECT_REMOVE);

    private static final int PAGE_SIZE = 10;
    private final String prefix;
    private final String prompt;

    FriendPicker(String prefix, String prompt) {
        this.prefix = prefix;
        this.prompt = prompt;
    }

    public String pagePrefix() {
        return prefix + "PAGE_";
    }

    public CallbackResult page(List<Friend> friends, int requested, Lang lang) {
        if (friends.isEmpty()) {
            return new CallbackResult(Messages.get(lang, Messages.FRIENDS_EMPTY),
                    MessageBuilder.withBackToMore(lang, MessageBuilder.emptyStateAddMarkup(lang)));
        }

        int pages = Math.ceilDiv(friends.size(), PAGE_SIZE);
        int page = Math.clamp(requested, 0, pages - 1);
        int from = page * PAGE_SIZE;
        var rows = new ArrayList<InlineKeyboardRow>();
        for (var friend : friends.subList(from, Math.min(from + PAGE_SIZE, friends.size()))) {
            var relationship = friend.getRelationship();
            String icon = relationship == null ? "" : " " + friend.relationshipLabel(lang).split(" ", 2)[0];
            String label = friend.getName() + icon + " — " + MessageBuilder.compactDate(friend);
            rows.add(new InlineKeyboardRow(button(label, prefix + friend.getId())));
        }
        var nav = new InlineKeyboardRow();
        if (page > 0) nav.add(button("◀", pagePrefix() + (page - 1)));
        if (page + 1 < pages) nav.add(button("▶", pagePrefix() + (page + 1)));
        if (!nav.isEmpty()) rows.add(nav);
        rows.add(MessageBuilder.backToMoreRow(lang));
        return new CallbackResult(Messages.get(lang, prompt), InlineKeyboardMarkup.builder().keyboard(rows).build());
    }
}
