package com.festiva.ai;

import com.festiva.IntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;

class AiUsageBudgetIntegrationTest extends IntegrationTestBase {
    @Autowired MongoTemplate mongo;
    private final Clock today = Clock.fixed(Instant.parse("2026-11-05T23:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void clean() { mongo.dropCollection(AiUsageBudget.COLLECTION); }

    @Test
    void concurrentCallsAndNewInstancesCannotRefillPersistentBudget() throws Exception {
        var budget = new AiUsageBudget(mongo, 5, today);
        assertThat(budget.reserve()).isTrue();
        try (var workers = Executors.newFixedThreadPool(8)) {
            var results = workers.invokeAll(IntStream.range(0, 30)
                    .<java.util.concurrent.Callable<Boolean>>mapToObj(i -> budget::reserve).toList());
            int allowed = 1;
            for (var result : results) if (result.get()) allowed++;
            assertThat(allowed).isEqualTo(5);
        }
        assertThat(new AiUsageBudget(mongo, 5, today).reserve()).isFalse();
        Clock tomorrow = Clock.fixed(today.instant().plusSeconds(86400), ZoneOffset.UTC);
        assertThat(new AiUsageBudget(mongo, 5, tomorrow).reserve()).isTrue();
        assertThat(mongo.getCollection(AiUsageBudget.COLLECTION).countDocuments()).isEqualTo(1);
    }

    @Test
    void zeroPausesPaidWorkWithoutCreatingUsageDocument() {
        assertThat(new AiUsageBudget(mongo, 0, today).reserve()).isFalse();
        assertThat(mongo.getCollection(AiUsageBudget.COLLECTION).countDocuments()).isZero();
    }

    @Test
    void aLateReservationCannotRewindTheDayOrRefillTheNewAllowance() {
        Clock tomorrow = Clock.offset(today, java.time.Duration.ofDays(1));
        var current = new AiUsageBudget(mongo, 2, tomorrow);
        var late = new AiUsageBudget(mongo, 2, today);

        assertThat(current.reserve()).isTrue();
        assertThat(late.reserve()).isFalse();
        assertThat(current.reserve()).isTrue();
        assertThat(late.reserve()).isFalse();
        assertThat(current.reserve()).isFalse();
    }

    @Test
    void aDamagedCounterCannotAuthorizePaidWork() {
        var record = new org.bson.Document("_id", "ics-name-extraction")
                .append("day", "2026-11-05").append("used", -1);
        var collection = mongo.getCollection(AiUsageBudget.COLLECTION);
        collection.insertOne(record);
        assertThat(new AiUsageBudget(mongo, 2, today).reserve()).isFalse();
        assertThat(collection.find().first()).isEqualTo(record);
    }
}
