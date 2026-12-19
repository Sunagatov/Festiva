package com.festiva.notification;

import com.festiva.friend.entity.Friend;
import com.mongodb.WriteConcern;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Updates.*;

/** Private durable evidence. Never export these documents as logs or metric labels. */
@Component
public class ReminderJournal {
    private final MongoTemplate mongo;
    public ReminderJournal(MongoTemplate mongo) { this.mongo = mongo; }
    private MongoCollection<Document> collection(String name) {
        return mongo.getCollection(name).withWriteConcern(WriteConcern.MAJORITY);
    }
    public String start(String trigger, Instant tick) {
        if ("scheduled".equals(trigger)) {
            long seconds = tick.getEpochSecond();
            tick = Instant.ofEpochSecond(seconds - Math.floorMod(seconds, 900));
        }
        String id = UUID.randomUUID().toString();
        Document prior = collection("reminder_scans").find(eq("trigger", "scheduled"))
                .sort(com.mongodb.client.model.Sorts.descending("tickAt")).first();
        boolean gap = "scheduled".equals(trigger) && prior != null
                && tick.toEpochMilli() - prior.getLong("tickAt") > 900_000;
        collection("reminder_scans").insertOne(new Document("_id", id).append("trigger", trigger)
                .append("tickAt", tick.toEpochMilli()).append("startedAt", System.currentTimeMillis())
                .append("coverageGap", gap).append("state", "RUNNING"));
        return id;
    }
    public void complete(String scan, boolean success, int expected, int accepted, int failures) {
        if (collection("reminder_scans").updateOne(and(eq("_id", scan), eq("state", "RUNNING")),
                combine(set("state", success ? "SUCCESS" : "FAILED"), set("completedAt", System.currentTimeMillis()),
                        set("expected", expected), set("accepted", accepted), set("failures", failures))).getModifiedCount() != 1)
            throw new IllegalStateException("REMINDER_SCAN_EVIDENCE_MISSING");
    }
    public static String occurrence(long user, String friend, LocalDate birthday, long leadDays) {
        if (friend == null || friend.isBlank()) throw new IllegalArgumentException("REMINDER_ID_MISSING");
        // No timezone/reviewer/run ID: changing those cannot bypass a previous uncertain send.
        return user + ":" + friend + ":" + birthday + ":" + leadDays;
    }
    public String decision(String scan, long user, Friend friend, LocalDate date, String zone, String reason) {
        return decision(scan, user, friend, date, zone, reason, false);
    }

    String decision(String scan, long user, Friend friend, LocalDate date, String zone, String reason, boolean snooze) {
        long lead = java.time.temporal.ChronoUnit.DAYS.between(date, friend.nextBirthday(date));
        String occurrence = occurrence(user, friend.getId(), friend.nextBirthday(date), lead) + (snooze ? ":snooze" : "");
        return record(scan, user, "friend", friend.getId(), occurrence, date, zone, reason);
    }

    String eventDecision(String scan, long user, String event, LocalDate target, long lead, LocalDate date, String zone, String reason) {
        return record(scan, user, "event", event, occurrence(user, "event:" + event, target, lead), date, zone, reason);
    }

    private String record(String scan, long user, String kind, String id, String occurrence, LocalDate date, String zone, String reason) {
        collection("reminder_decisions").insertOne(new Document("_id", scan + ":" + user + ":" + ("event".equals(kind) ? "event:" : "") + id)
                .append("scan", scan).append("occurrence", occurrence).append("user", user)
                .append(kind, id).append("localDate", date.toString()).append("zone", zone)
                .append("reason", reason).append("observedAt", System.currentTimeMillis()));
        if ("EXPECTED".equals(reason)) {
            collection("reminder_occurrences").updateOne(eq("_id", occurrence),
                    setOnInsert(new Document("state", "EXPECTED").append("scan", scan).append("localDate", date.toString())
                            .append("zone", zone).append("expectedAt", System.currentTimeMillis()).append("attempted", false)),
                    new com.mongodb.client.model.UpdateOptions().upsert(true));
        }
        return occurrence;
    }
    // A single explicit follow-up on an accepted birthday notification. Never mutate its receipt.
    boolean snooze(String parent, Instant due) {
        return collection("reminder_occurrences").updateOne(and(eq("_id", parent), eq("state", "ACCEPTED"),
                        exists("followUp", false)),
                combine(set("followUp", "PENDING"), set("snoozeAt", due.toEpochMilli()),
                        set("requestedAt", System.currentTimeMillis()))).getModifiedCount() == 1;
    }

    boolean congratulated(String parent) {
        return collection("reminder_occurrences").updateOne(and(eq("_id", parent), eq("state", "ACCEPTED"),
                        or(exists("followUp", false), eq("followUp", "PENDING"))),
                combine(set("followUp", "DONE"), set("doneAt", System.currentTimeMillis()))).getModifiedCount() == 1;
    }

    boolean takeSnooze(String parent, Instant now, boolean enabled, String scan) {
        return collection("reminder_occurrences").updateOne(and(eq("_id", parent), eq("state", "ACCEPTED"),
                        eq("followUp", "PENDING"), lte("snoozeAt", now.toEpochMilli())),
                combine(set("followUp", enabled ? "DISPATCHED" : "DISABLED"), set("followUpScan", scan)))
                .getModifiedCount() == 1 && enabled;
    }

    public String state(String id) {
        Document d = collection("reminder_occurrences").find(eq("_id", id)).first();
        if (d == null) throw new IllegalStateException("REMINDER_EVIDENCE_MISSING");
        return d.getString("state");
    }
    public boolean claim(String id) {
        return collection("reminder_occurrences").findOneAndUpdate(and(eq("_id", id), eq("state", "EXPECTED")),
                combine(set("state", "SENDING"), set("attempted", true), set("attemptedAt", System.currentTimeMillis())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)) != null;
    }
    public void outcome(String id, String outcome) {
        if (!java.util.Set.of("ACCEPTED", "UNKNOWN", "FAILED", "BLOCKED").contains(outcome))
            throw new IllegalArgumentException("REMINDER_OUTCOME_INVALID");
        if (collection("reminder_occurrences").updateOne(and(eq("_id", id), eq("state", "SENDING")),
                combine(set("state", outcome), set("outcomeAt", System.currentTimeMillis()))).getModifiedCount() != 1)
            throw new IllegalStateException("REMINDER_OUTCOME_CONFLICT");
    }
}
