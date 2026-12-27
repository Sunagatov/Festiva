package com.festiva.friend.workflow;

import com.festiva.friend.entity.Friend;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class FriendWorkflowSessionService {

    private final Cache<Long, FriendWorkflowSession> cache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(1))
            .build();
    private final FriendWorkflowSessionRepository repository;

    private FriendWorkflowSession session(long userId) {
        return cache.get(userId, id -> {
            FriendWorkflowSession session = repository.findById(id).orElse(new FriendWorkflowSession());
            if (session.getLastActivity() != null
                    && session.getLastActivity().isBefore(LocalDateTime.now().minusHours(1))) {
                session = new FriendWorkflowSession();
            }
            session.setUserId(id);
            session.touch();
            return session;
        });
    }

    private void save(FriendWorkflowSession session) {
        session.touch();
        try {
            repository.save(session);
            cache.put(session.getUserId(), session);
        } catch (RuntimeException failure) {
            // The database may or may not have accepted this change. Reload on the next interaction.
            cache.invalidate(session.getUserId());
            throw failure;
        }
    }

    public void clear(long userId) {
        var empty = new FriendWorkflowSession();
        empty.setUserId(userId);
        save(empty);
    }

    public void remove(long userId) {
        cache.invalidate(userId);
        repository.deleteById(userId);
    }

    public String preview(long user, Friend draft) {
        String token = java.util.UUID.randomUUID().toString();
        var session = session(user);
        session.setDraftToken(token);
        session.setDraft(draft);
        save(session);
        return token;
    }

    public Friend draft(long user, String token) {
        var session = session(user);
        return token.equals(session.getDraftToken()) ? session.getDraft() : null;
    }

    public void startCardInput(long user, String id, String origin) {
        var session = session(user);
        session.setPendingId(id);
        session.setCardOrigin(origin);
        save(session);
    }

    public String origin(long user) { return session(user).getCardOrigin(); }

    public void setPendingName(long userId, String name) {
        var session = session(userId);
        session.setPendingName(name);
        save(session);
    }

    public String getPendingName(long userId) {
        return session(userId).getPendingName();
    }

    public void setPendingId(long userId, String id) {
        var session = session(userId);
        session.setPendingId(id);
        save(session);
    }

    public String getPendingId(long userId) {
        return session(userId).getPendingId();
    }

    public void setPendingDate(long user, Integer year, int month, int day, boolean typed) {
        var session = session(user);
        session.setPendingYear(year);
        session.setPendingMonth(month);
        session.setPendingDay(day);
        session.setTypedDate(typed);
        save(session);
    }

    public boolean typedDate(long user) { return session(user).isTypedDate(); }

    public void setPendingYear(long userId, Integer year) {
        var session = session(userId);
        session.setPendingYear(year);
        save(session);
    }

    public Integer getPendingYear(long userId) {
        return session(userId).getPendingYear();
    }

    public void setPendingMonth(long userId, Integer month) {
        var session = session(userId);
        session.setPendingMonth(month);
        save(session);
    }

    public Integer getPendingMonth(long userId) {
        return session(userId).getPendingMonth();
    }

    public Integer getPendingDay(long userId) {
        return session(userId).getPendingDay();
    }

    public void setYearPageOffset(long userId, int offset) {
        var session = session(userId);
        session.setYearPageOffset(offset);
        save(session);
    }

    public int getYearPageOffset(long userId) {
        return session(userId).getYearPageOffset();
    }
}
