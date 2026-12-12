package com.festiva.friend.api;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.notification.ReminderInterval;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class FriendService {

    public static final int FRIEND_CAP = 100;
    public static final int JUBILEE_INTERVAL = 5;
    private static final int LEAP_YEAR = 2000;

    private final FriendMongoRepository friendRepository;

    public void addFriend(long telegramUserId, Friend friend) {
        insert(telegramUserId, friend, false);
    }

    /** Interactive add only. Imports retain conservative name-only duplicate protection. */
    public void addBirthday(long telegramUserId, Friend friend) {
        insert(telegramUserId, friend, true);
    }

    private void insert(long telegramUserId, Friend friend, boolean allowNamesake) {
        if (friend == null) {
            throw new IllegalArgumentException("Friend cannot be null");
        }

        String sanitizedName = sanitizeName(friend.getName());
        var matches = namesakes(telegramUserId, sanitizedName);
        boolean namesake = !matches.isEmpty();
        if (namesake && !allowNamesake) throw new IllegalArgumentException("Duplicate name");
        if (namesake) checkDistinctBirthday(matches, friend);

        ensureCapNotExceeded(telegramUserId);

        friend.setTelegramUserId(telegramUserId);
        friend.setName(sanitizedName);
        if (namesake) distinguish(friend);

        try {
            friendRepository.insert(friend);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("Friend with this name already exists", e);
        }
    }

    private void ensureCapNotExceeded(long telegramUserId) {
        if (friendRepository.countByTelegramUserId(telegramUserId) >= FRIEND_CAP) {
            throw new IllegalArgumentException("Friend cap reached");
        }
    }

    public boolean friendExists(long telegramUserId, String name) {
        return !namesakes(telegramUserId, name).isEmpty();
    }

    public void deleteFriend(long telegramUserId, String name) {
        var matches = namesakes(telegramUserId, name);
        if (matches.size() == 1) deleteFriendById(matches.getFirst().getId(), telegramUserId);
    }

    private List<Friend> namesakes(long user, String name) {
        String key = Friend.normalizeName(name);
        return getFriends(user).stream().filter(f -> key.equals(Friend.normalizeName(f.getName()))).toList();
    }

    private void checkDistinctBirthday(List<Friend> matches, Friend candidate) {
        for (Friend other : matches) {
            if (!java.util.Objects.equals(candidate.getId(), other.getId())
                    && other.getBirthMonthDay().equals(candidate.getBirthMonthDay())
                    && (!other.hasYear() || !candidate.hasYear() || other.getBirthYear().equals(candidate.getBirthYear()))) {
                throw new IllegalArgumentException("Duplicate birthday");
            }
        }
    }

    // Keep legacy keys and the existing unique index. NUL cannot occur in a validated display name.
    private void distinguish(Friend f) {
        f.setNormalizedName(Friend.normalizeName(f.getName()) + '\0' + f.getBirthMonthDay() + ":" + f.getBirthYear());
    }

    public void updateNote(long user, String id, String note) {
        if (note != null && (note.isBlank() || note.codePointCount(0, note.length()) > 500))
            throw new IllegalArgumentException("Invalid note");
        findOwnedFriend(id, user).ifPresent(f -> {
            f.setNote(note);
            friendRepository.save(f);
        });
    }

    public static boolean validUsername(String value) {
        return value != null && value.matches("[A-Za-z][A-Za-z0-9_]{3,30}[A-Za-z0-9]");
    }

    public void updateUsername(long user, String id, String username) {
        if (username != null && !validUsername(username)) throw new IllegalArgumentException("Invalid username");
        findOwnedFriend(id, user).ifPresent(f -> {
            f.setTelegramUsername(username);
            friendRepository.save(f);
        });
    }

    public void updateIntervals(long user, String id, Integer mask) {
        if (mask != null) ReminderInterval.checked(mask);
        findOwnedFriend(id, user).ifPresent(f -> {
            f.setReminderMask(mask);
            friendRepository.save(f);
        });
    }

    public void deleteFriendById(String id, long telegramUserId) {
        friendRepository.deleteByIdAndTelegramUserId(id, telegramUserId);
    }

    public java.util.Optional<Friend> findOwnedFriend(String id, long telegramUserId) {
        return friendRepository.findByIdAndTelegramUserId(id, telegramUserId);
    }

    public void deleteAllFriends(long telegramUserId) {
        friendRepository.deleteByTelegramUserId(telegramUserId);
    }

    public void updateFriendNameById(String id, long telegramUserId, String newName) {
        String sanitizedName = sanitizeName(newName);
        findOwnedFriend(id, telegramUserId).ifPresent(friend -> {
            String newNormalized = Friend.normalizeName(sanitizedName);
            String currentNormalized = Friend.normalizeName(friend.getName());

            if (!newNormalized.equals(currentNormalized)
                    && friendExists(telegramUserId, sanitizedName)) {
                throw new IllegalArgumentException("Friend with this name already exists");
            }

            boolean keepKey = newNormalized.equals(currentNormalized);
            String originalKey = friend.getNormalizedName();
            friend.setName(sanitizedName);
            if (keepKey) friend.setNormalizedName(originalKey);
            try {
                friendRepository.save(friend);
            } catch (DuplicateKeyException e) {
                throw new IllegalArgumentException("Friend with this name already exists", e);
            }
        });
    }

    public void updateFriendDateById(String id, long telegramUserId, Integer year, int month, int day) {
        var existing = findOwnedFriend(id, telegramUserId);
        if (existing.isEmpty()) {
            return;
        }

        try {
            if (year != null) {
                @SuppressWarnings("unused")
                java.time.LocalDate validDate = java.time.LocalDate.of(year, month, day);
            } else {
                @SuppressWarnings("unused")
                java.time.MonthDay validMonthDay = java.time.MonthDay.of(month, day);
            }
        } catch (java.time.DateTimeException e) {
            throw new IllegalArgumentException("Invalid date: " +
                    (year != null ? year + "-" : "") + month + "-" + day, e);
        }

        Friend friend = existing.get();
        friend.setBirthYear(year);
        friend.setBirthMonth(month);
        friend.setBirthDay(day);
        checkDistinctBirthday(namesakes(telegramUserId, friend.getName()), friend);
        if (friend.getNormalizedName() != null && friend.getNormalizedName().contains("\0")) distinguish(friend);
        friendRepository.save(friend);
    }

    public void updateFriendRelationshipById(String id, long telegramUserId, com.festiva.friend.entity.Relationship relationship) {
        findOwnedFriend(id, telegramUserId).ifPresent(f -> {
            f.setRelationship(relationship);
            friendRepository.save(f);
        });
    }

    public boolean toggleFriendNotifyById(String id, long telegramUserId) {
        var ref = new Object() { boolean newValue = true; };
        findOwnedFriend(id, telegramUserId).ifPresent(f -> {
            f.setNotifyEnabled(!f.isNotifyEnabled());
            friendRepository.save(f);
            ref.newValue = f.isNotifyEnabled();
        });
        return ref.newValue;
    }

    public List<Friend> getFriends(long telegramUserId) {
        return friendRepository.findByTelegramUserId(telegramUserId);
    }

    public List<Friend> getFriendsSortedByDayMonth(long telegramUserId) {
        return friendRepository.findByTelegramUserId(telegramUserId).stream()
                .sorted(Comparator.comparing(f -> java.time.LocalDate.of(LEAP_YEAR, f.getBirthMonth(), f.getBirthDay())))
                .toList();
    }

    public List<Long> getAllUserIds() {
        return friendRepository.findDistinctTelegramUserIds();
    }

    public Map<Long, List<Friend>> getFriendsByUserIds(List<Long> userIds) {
        return friendRepository.findByTelegramUserIdIn(userIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(Friend::getTelegramUserId));
    }

    private String sanitizeName(String name) {
        String sanitized = name == null ? null : name.trim();
        if (sanitized == null || sanitized.isBlank() || sanitized.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Friend name cannot be blank");
        }
        if (sanitized.length() > 100) {
            throw new IllegalArgumentException("Friend name cannot be longer than 100 characters");
        }
        return sanitized;
    }
}
