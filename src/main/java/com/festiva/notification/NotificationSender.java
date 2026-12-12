package com.festiva.notification;

import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

public interface NotificationSender {

    /** True means provider acceptance; false means uncertain, never safe to resend blindly. */
    boolean send(long telegramUserId, String text,
                 InlineKeyboardMarkup markup);

    final class RejectedException extends RuntimeException {
        public RejectedException() { super("TELEGRAM_REJECTED"); }
    }

    /** The recipient has blocked the bot. Further sends in this run cannot succeed. */
    final class RecipientUnavailableException extends RuntimeException {
        public RecipientUnavailableException() {
            super("Telegram recipient has blocked the bot");
        }
    }
}
