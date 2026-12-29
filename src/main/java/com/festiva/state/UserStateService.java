package com.festiva.state;

import com.festiva.friend.workflow.FriendWorkflowSessionService;
import com.festiva.importing.PendingIcsImportService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
@SuppressWarnings("unused")
public class UserStateService {

    private final Cache<Long, UserSession> cache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(1))
            .build();
    private final UserSessionRepository sessionRepository;
    private final FriendWorkflowSessionService friendWorkflowSessionService;
    private final PendingIcsImportService pendingIcsImportService;

    @Autowired
    public UserStateService(UserSessionRepository sessionRepository,
                            FriendWorkflowSessionService friendWorkflowSessionService,
                            PendingIcsImportService pendingIcsImportService) {
        this.sessionRepository = sessionRepository;
        this.friendWorkflowSessionService = friendWorkflowSessionService;
        this.pendingIcsImportService = pendingIcsImportService;
    }

    private UserSession session(long userId) {
        var current = cache.get(userId, id -> {
            var saved = sessionRepository.findById(id).orElse(null);
            if (saved == null || saved.getState() == null) return null;
            // Only the current in-memory prompt can authorize a removal.
            if (saved.getState() == BotState.WAITING_FOR_REMOVE_CONFIRM) saved.setState(BotState.IDLE);
            return saved;
        });
        if (current != null && SessionExpiry.active(current.getLastActivity(), LocalDateTime.now())) return current;
        var fresh = new UserSession();
        fresh.setUserId(userId);
        fresh.touch();
        cache.put(userId, fresh);
        return fresh;
    }
    
    private void saveSession(UserSession session) {
        session.touch();
        try {
            sessionRepository.save(session);
        } catch (RuntimeException failure) {
            cache.invalidate(session.getUserId());
            throw failure;
        }
    }

    public BotState getState(long userId) { return session(userId).getState(); }
    public void setState(long userId, BotState state) { 
        UserSession current = session(userId);
        current.setPendingRemoval(null);
        current.setState(state);
        saveSession(current);
    }

    public String beginRemoval(long userId, String target) {
        setState(userId, BotState.WAITING_FOR_REMOVE_CONFIRM);
        // Short enough for a Telegram callback with a MongoDB id and the legacy prefix.
        String token = Long.toHexString(java.util.UUID.randomUUID().getLeastSignificantBits());
        session(userId).setPendingRemoval(target + ":" + token);
        return token;
    }

    public boolean consumeRemoval(long userId, String target, String token) {
        UserSession current = session(userId);
        if (current.getState() != BotState.WAITING_FOR_REMOVE_CONFIRM
                || !(target + ":" + token).equals(current.getPendingRemoval())) return false;
        clearState(userId);
        return true;
    }

    public void beginEvent(long userId, String idOrType) {
        session(userId).setPendingEvent(idOrType);
        setState(userId, BotState.WAITING_FOR_EVENT);
    }

    public String pendingEvent(long userId) {
        return session(userId).getPendingEvent();
    }

    public void clearState(long userId) {
        try {
            friendWorkflowSessionService.clear(userId);
            pendingIcsImportService.delete(userId);
        } catch (RuntimeException failure) {
            // Discard single-use confirmations and reload the stored state on the next update.
            cache.invalidate(userId);
            throw failure;
        }
        UserSession current = session(userId);
        current.setPendingEvent(null);
        current.setPendingRemoval(null);
        current.setState(BotState.IDLE);
        saveSession(current);
    }

    public void removeSession(long userId) {
        cache.invalidate(userId);
        sessionRepository.deleteById(userId);
        friendWorkflowSessionService.remove(userId);
    }

    public void setLastSearchQuery(long userId, String query) {
        var current = session(userId);
        current.setLastSearchQuery(query);
        saveSession(current);
    }

    public String getLastSearchQuery(long userId) {
        return session(userId).getLastSearchQuery();
    }
}
