package com.festiva.state;

import java.time.LocalDateTime;

/** Cache access and asynchronous MongoDB TTL cleanup do not authorize an old prompt. */
public final class SessionExpiry {
    private SessionExpiry() {}

    public static boolean active(LocalDateTime savedAt, LocalDateTime now) {
        return savedAt != null && !savedAt.isAfter(now) && savedAt.isAfter(now.minusHours(1));
    }
}
