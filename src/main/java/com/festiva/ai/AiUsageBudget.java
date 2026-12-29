package com.festiva.ai;

import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate;
import org.springframework.data.mongodb.core.query.BasicQuery;
import org.springframework.stereotype.Component;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/** One atomic Mongo document; restarting or switching users cannot refill it. */
@Component
public class AiUsageBudget {
    static final String COLLECTION = "festiva_ai_usage";
    private final MongoTemplate mongo;
    private final long limit;
    private final Clock clock;
    private final MeterRegistry registry;

    @org.springframework.beans.factory.annotation.Autowired
    public AiUsageBudget(MongoTemplate mongo, @Value("${ai.daily-call-limit:100}") long limit, MeterRegistry registry) {
        this(mongo, limit, Clock.systemUTC(), registry);
    }

    AiUsageBudget(MongoTemplate mongo, long limit) {
        this(mongo, limit, Clock.systemUTC());
    }

    AiUsageBudget(MongoTemplate mongo, long limit, Clock clock) {
        this(mongo, limit, clock, new SimpleMeterRegistry());
    }

    AiUsageBudget(MongoTemplate mongo, long limit, Clock clock, MeterRegistry registry) {
        if (limit < 0) throw new IllegalArgumentException("AI daily allowance cannot be negative");
        this.mongo = mongo;
        this.limit = limit;
        this.clock = clock;
        this.registry = registry;
    }

    public boolean reserve() {
        if (limit == 0) return decision(false, "blocked");
        String day = LocalDate.now(clock).toString();
        // ISO dates sort chronologically. A late request must never rewind a newer day's counter.
        var available = new Document("$type", List.of("int", "long")).append("$gte", 0).append("$lt", limit);
        var query = new BasicQuery(new Document("_id", "ics-name-extraction").append("$or", List.of(
                new Document("day", new Document("$lt", day)),
                new Document("day", day).append("used", available))));
        var used = new Document("$cond", List.of(new Document("$eq", List.of("$day", day)),
                new Document("$add", List.of("$used", 1)), 1));
        var update = AggregationUpdate.from(List.of((AggregationOperation) context ->
                new Document("$set", new Document("day", day).append("used", used))));
        try {
            var options = FindAndModifyOptions.options().upsert(true).returnNew(true);
            boolean reserved = mongo.findAndModify(query, update, options, Document.class, COLLECTION) != null;
            return decision(reserved, reserved ? "allowed" : "unavailable");
        } catch (DuplicateKeyException ignored) {
            // An existing document failed the reservation predicate. Its unique _id prevents a refill.
            return decision(false, "blocked");
        } catch (DataAccessException ignored) {
            return decision(false, "unavailable"); // Skip optional paid work when the allowance cannot be checked.
        }
    }

    private boolean decision(boolean allowed, String outcome) {
        registry.counter("festiva.ai.quota.decisions", "outcome", outcome).increment();
        return allowed;
    }
}
