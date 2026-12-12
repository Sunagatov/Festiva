package com.festiva.notification;

import com.festiva.friend.entity.Friend;
import io.micrometer.core.instrument.MeterRegistry;
import org.bson.Document;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Sorts.descending;

/** Read-only, aggregate bot evidence; expose on the private operations interface only. */
@Component
@Endpoint(id = "botevidence")
public class BotEvidenceEndpoint {
    private final MongoTemplate mongo;
    private final MeterRegistry meters;
    public BotEvidenceEndpoint(MongoTemplate mongo, MeterRegistry meters) { this.mongo = mongo; this.meters = meters; }

    @ReadOperation
    public Map<String, Object> evidence() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schema", 1);
        result.put("pollResult", gauge("festiva.telegram.poll.last.result"));
        result.put("pollCompletedAt", gauge("festiva.telegram.poll.last.completed.seconds"));
        result.put("pollSuccessAt", gauge("festiva.telegram.poll.last.success.seconds"));
        result.put("pollFailures", meters.get("festiva.telegram.poll.failures").counter().count());
        // A real birthday-data read and domain decision, not a ping or connection-pool metric.
        try {
            Friend friend = mongo.findOne(new org.springframework.data.mongodb.core.query.Query().limit(1), Friend.class);
            if (friend != null) friend.nextBirthday(LocalDate.now(ZoneOffset.UTC));
            mongo.getCollection("user_preferences").find().limit(1).first();
            result.put("databaseOk", true);
            result.put("databaseReadAt", System.currentTimeMillis());
            Document latest = mongo.getCollection("reminder_scans").find(eq("trigger", "scheduled"))
                    .sort(descending("startedAt")).first();
            result.put("scanStartedAt", latest == null ? 0 : latest.get("startedAt"));
            result.put("scanCompletedAt", latest == null ? 0 : latest.getOrDefault("completedAt", 0));
            result.put("scanSuccess", latest != null && "SUCCESS".equals(latest.getString("state")));
            result.put("unresolvedFailedScans", mongo.getCollection("reminder_scans").countDocuments(
                    and(eq("state", "FAILED"), ne("reconciled", true))));
            result.put("scanCoverageGaps", mongo.getCollection("reminder_scans").countDocuments(eq("coverageGap", true)));
            result.put("unfinishedScans", mongo.getCollection("reminder_scans").countDocuments(eq("state", "RUNNING")));
            Document missing = mongo.getCollection("reminder_decisions").aggregate(java.util.List.of(
                    new Document("$match", new Document("reason", "EXPECTED")),
                    new Document("$lookup", new Document("from", "reminder_occurrences").append("localField", "occurrence")
                            .append("foreignField", "_id").append("as", "receipt")),
                    new Document("$match", new Document("receipt", new Document("$size", 0))),
                    new Document("$count", "count"))).first();
            result.put("missingReminders", missing == null ? 0L : ((Number) missing.get("count")).longValue());
            result.put("unresolvedReminders", mongo.getCollection("reminder_occurrences").countDocuments(ne("state", "ACCEPTED")));
        } catch (RuntimeException unavailable) {
            // Exception/provider text may contain database addresses or private record contents.
            result.put("databaseOk", false);
            result.put("databaseReadAt", 0);
        }
        result.put("observedAt", System.currentTimeMillis());
        return result;
    }
    private double gauge(String name) {
        var meter = meters.find(name).gauge();
        return meter == null ? 0 : meter.value();
    }
}
