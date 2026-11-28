package com.festiva.notification;

public interface NotificationSender {

    boolean send(long telegramUserId, String text);

    /** The recipient has blocked the bot. Further sends in this run cannot succeed. */
    final class RecipientUnavailableException extends RuntimeException {
        public RecipientUnavailableException() {
            super("Telegram recipient has blocked the bot");
        }
    }
}
