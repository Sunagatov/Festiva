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

    public String save(long userId, List<Friend> friends) {
        if (friends.isEmpty()) throw new IllegalArgumentException("Empty import preview");
        var pending = new PendingIcsImport(userId, friends);
        pending.setCreatedAt(LocalDateTime.now(clock));
        pendingIcsImportRepository.deleteByUserId(userId);
        return pendingIcsImportRepository.save(pending).getId();
    }

    public PendingIcsImport get(long userId) {
        // MongoDB TTL cleanup is asynchronous. Check the original preview time on every click.
        LocalDateTime now = LocalDateTime.now(clock);
        return pendingIcsImportRepository.findByUserId(userId)
                .filter(pending -> pending.getCreatedAt() != null && !pending.getCreatedAt().isAfter(now)
                        && pending.getCreatedAt().isAfter(now.minusHours(1)))
                .orElse(null);
    }

    public void delete(long userId) {
        pendingIcsImportRepository.deleteByUserId(userId);
    }
}
