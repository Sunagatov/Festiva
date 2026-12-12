package com.festiva.friend.repository;

import com.festiva.friend.entity.Friend;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

@SuppressWarnings("unused")
public interface FriendMongoRepository extends MongoRepository<Friend, String> {

    List<Friend> findByTelegramUserId(long telegramUserId);

    List<Friend> findByTelegramUserIdIn(List<Long> telegramUserIds);

    java.util.Optional<Friend> findByIdAndTelegramUserId(String id, long telegramUserId);

    void deleteByIdAndTelegramUserId(String id, long telegramUserId);

    void deleteByTelegramUserId(long telegramUserId);

    long countByTelegramUserId(long telegramUserId);

    @Aggregation("{ $group: { _id: '$telegramUserId' } }")
    List<Long> findDistinctTelegramUserIds();
}
