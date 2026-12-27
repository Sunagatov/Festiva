package com.festiva.friend.api;

import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import com.festiva.friend.repository.FriendMongoRepository;
import com.festiva.notification.ReminderInterval;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@SuppressWarnings("unused")
public class FriendService {

    public static final int FRIEND_CAP = 100;
    public static final int JUBILEE_INTERVAL = 5;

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

        String sanitizedName = Friend.sanitizeName(friend.getName());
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

    public record ImportResult(int saved, List<String> duplicates, int invalid, int unconfirmed,
                               int overCapacity, boolean capReached) {}

    /** Recheck the owner's current list at confirmation, including namesakes and changes since preview. */
    public ImportResult importFriends(long user, List<Friend> candidates) {
        if (candidates.isEmpty()) return new ImportResult(0, List.of(), 0, 0, 0, false);
        // Telegram updates run serially. Keep this snapshot local to one batch, never across prompts.
        var current = getFriends(user);
        var names = new HashSet<String>();
        for (Friend friend : current) names.add(Friend.normalizeName(friend.getName()));
        var duplicates = new ArrayList<String>();
        int saved = 0;
        int invalid = 0;
        int unconfirmed = 0;
        int overCapacity = 0;
        for (Friend friend : candidates) {
            String name;
            try {
                name = Friend.sanitizeName(friend == null ? null : friend.getName());
                Friend.validateBirthday(friend.getBirthYear(), friend.getBirthMonth(), friend.getBirthDay());
            } catch (IllegalArgumentException malformed) {
                invalid++;
                continue;
            }
            if (!names.add(Friend.normalizeName(name))) {
                duplicates.add(name);
                continue;
            }
            if (current.size() + saved + unconfirmed >= FRIEND_CAP) {
                overCapacity++;
                continue;
            }
            friend.setTelegramUserId(user);
            friend.setName(name);
            try {
                friendRepository.insert(friend);
                saved++;
            } catch (DuplicateKeyException conflict) {
                duplicates.add(name);
            } catch (DataAccessException failure) {
                // The insert may have reached MongoDB. Reserve its name and slot and never replay it.
                unconfirmed++;
            }
        }
        return new ImportResult(saved, List.copyOf(duplicates), invalid, unconfirmed, overCapacity,
                current.size() + saved >= FRIEND_CAP);
    }

    private void ensureCapNotExceeded(long telegramUserId) {
        if (friendRepository.countByTelegramUserId(telegramUserId) >= FRIEND_CAP) {
            throw new IllegalArgumentException("Friend cap reached");
        }
    }

    public boolean friendExists(long telegramUserId, String name) {
        return !namesakes(telegramUserId, name).isEmpty();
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
        String sanitizedName = Friend.sanitizeName(newName);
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

        Friend.validateBirthday(year, month, day);

        Friend friend = existing.get();
        friend.setBirthYear(year);
        friend.setBirthMonth(month);
        friend.setBirthDay(day);
        checkDistinctBirthday(namesakes(telegramUserId, friend.getName()), friend);
        if (friend.getNormalizedName() != null && friend.getNormalizedName().contains("\0")) distinguish(friend);
        friendRepository.save(friend);
    }

    public boolean updateFriendRelationshipById(String id, long telegramUserId, Relationship relationship, String custom) {
        var friend = findOwnedFriend(id, telegramUserId).orElse(null);
        if (friend == null) return false;
        if (custom == null) friend.setRelationship(relationship);
        else friend.setCustomRelationship(custom);
        friendRepository.save(friend);
        return true;
    }

    public java.util.Optional<Friend> setNotifications(String id, long user, boolean enabled) {
        return findOwnedFriend(id, user).map(friend -> {
            if (friend.isNotifyEnabled() == enabled) return friend;
            friend.setNotifyEnabled(enabled);
            return friendRepository.save(friend);
        });
    }

    public List<Friend> getFriends(long telegramUserId) {
        return friendRepository.findByTelegramUserId(telegramUserId);
    }

    public List<Friend> getFriendsSortedByDayMonth(long telegramUserId) {
        return friendRepository.findByTelegramUserId(telegramUserId).stream()
                .sorted(Comparator.comparing(Friend::getBirthMonthDay))
                .toList();
    }

    public List<Long> getAllUserIds() {
        return friendRepository.findDistinctTelegramUserIds();
    }

    /** Check the independently loaded recipient list against all saved birthdays. */
    public boolean incompleteReminderRead(int loaded) {
        return friendRepository.count() != loaded;
    }

    public Map<Long, List<Friend>> getFriendsByUserIds(List<Long> userIds) {
        return friendRepository.findByTelegramUserIdIn(userIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(Friend::getTelegramUserId));
    }
}
