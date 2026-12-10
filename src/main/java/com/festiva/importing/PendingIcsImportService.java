package com.festiva.importing;

import com.festiva.friend.entity.Friend;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@SuppressWarnings("unused")
public class PendingIcsImportService {

    private final PendingIcsImportRepository pendingIcsImportRepository;
    private final Clock clock;

    @Autowired
    public PendingIcsImportService(PendingIcsImportRepository pendingIcsImportRepository) {
        this(pendingIcsImportRepository, Clock.systemDefaultZone());
    }

    PendingIcsImportService(PendingIcsImportRepository pendingIcsImportRepository, Clock clock) {
        this.pendingIcsImportRepository = pendingIcsImportRepository;
        this.clock = clock;
    }

    public void save(long userId, List<Friend> friends) {
        pendingIcsImportRepository.deleteByUserId(userId);
        if (friends != null && !friends.isEmpty()) {
            var pending = new PendingIcsImport(userId, friends);
            pending.setCreatedAt(LocalDateTime.now(clock));
            pendingIcsImportRepository.save(pending);
        }
    }

    public List<Friend> get(long userId) {
        // MongoDB TTL cleanup is asynchronous; it must not decide whether confirmation is valid.
        LocalDateTime cutoff = LocalDateTime.now(clock).minusHours(1);
        return pendingIcsImportRepository.findByUserId(userId)
                .filter(pending -> pending.getCreatedAt() != null && pending.getCreatedAt().isAfter(cutoff))
                .map(PendingIcsImport::getFriends)
                .orElse(null);
    }

    public void delete(long userId) {
        pendingIcsImportRepository.deleteByUserId(userId);
    }
}
