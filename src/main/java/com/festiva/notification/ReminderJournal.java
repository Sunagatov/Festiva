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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Projections.include;
import static com.mongodb.client.model.Updates.*;

/** Private durable evidence. Never export these documents as logs or metric labels. */
@Component
public class ReminderJournal {
    private final MongoTemplate mongo;
    public ReminderJournal(MongoTemplate mongo) { this.mongo = mongo; }
    private MongoCollection<Document> collection(String name) {
        return mongo.getCollection(name).withWriteConcern(WriteConcern.MAJORITY);
    }
    static final long SLOT_MILLIS = 15 * 60_000L;

    static Instant slot(Instant instant) {
        long millis = instant.toEpochMilli();
        return Instant.ofEpochMilli(millis - Math.floorMod(millis, SLOT_MILLIS));
    }

    public String start(String trigger, Instant tick) {
        if ("scheduled".equals(trigger)) tick = slot(tick);
        String id = UUID.randomUUID().toString();
        Document prior = collection("reminder_scans").find(eq("trigger", "scheduled"))
                .sort(com.mongodb.client.model.Sorts.descending("tickAt")).first();
        boolean gap = "scheduled".equals(trigger) && prior != null
                && tick.toEpochMilli() - prior.getLong("tickAt") > SLOT_MILLIS;
        collection("reminder_scans").insertOne(new Document("_id", id).append("trigger", trigger)
                .append("tickAt", tick.toEpochMilli()).append("startedAt", System.currentTimeMillis())
                .append("coverageGap", gap).append("state", "RUNNING"));
        return id;
    }

    static final class Coverage {
        int outsideHour;
        int outsideDate;
        int suppressed;
        int unavailable;
        final List<String> planned = new ArrayList<>();
    }

    void complete(String scan, boolean success, int expected, int accepted, int failures, Coverage coverage) {
        if (collection("reminder_scans").updateOne(and(eq("_id", scan), eq("state", "RUNNING")),
                combine(set("state", success ? "SUCCESS" : "FAILED"), set("completedAt", System.currentTimeMillis()),
                        set("expected", expected), set("accepted", accepted), set("failures", failures),
                        set("outsideHour", coverage.outsideHour), set("outsideDate", coverage.outsideDate),
                        set("suppressed", coverage.suppressed), set("unavailable", coverage.unavailable), set("planned", coverage.planned))).getModifiedCount() != 1)
            throw new IllegalStateException("REMINDER_SCAN_EVIDENCE_MISSING");
    }
    public static String occurrence(long user, String friend, LocalDate birthday, long leadDays) {
        if (friend == null || friend.isBlank()) throw new IllegalArgumentException("REMINDER_ID_MISSING");
        // No timezone/reviewer/run ID: changing those cannot bypass a previous uncertain send.
        return user + ":" + friend + ":" + birthday + ":" + leadDays;
    }
    public String decision(String scan, long user, Friend friend, LocalDate date, String zone, String reason) {
        LocalDate birthday = friend.nextBirthday(date);
        long lead = java.time.temporal.ChronoUnit.DAYS.between(date, birthday);
        String occurrence = occurrence(user, friend.getId(), birthday, lead);
        return decision(scan, user, friend, date, zone, reason, occurrence).occurrence();
    }

    record Decision(String occurrence, String reason, boolean alreadyAccepted) {
        boolean expected() { return "EXPECTED".equals(reason); }
        boolean previouslyBlocked() { return "PREVIOUSLY_BLOCKED".equals(reason); }
    }

    Decision decision(String scan, long user, Friend friend, LocalDate date, String zone, String reason, String occurrence) {
        return record(scan, user, "friend", friend.getId(), occurrence, date, zone, reason);
    }

    Decision eventDecision(String scan, long user, String event, LocalDate target, long lead, LocalDate date, String zone, String reason) {
        return record(scan, user, "event", event, occurrence(user, "event:" + event, target, lead), date, zone, reason);
    }

    private Decision record(String scan, long user, String kind, String id, String occurrence, LocalDate date, String zone, String reason) {
        var decisions = collection("reminder_decisions");
        var receipts = collection("reminder_occurrences");
        var prior = "EXPECTED".equals(reason) ? receipts.find(eq("_id", occurrence))
                .projection(include("state")).first() : null;
        String state = prior == null ? null : prior.getString("state");
        // Unblocking cannot reopen a terminal occurrence, even during the same local hour.
        if ("BLOCKED".equals(state) || "SUPPRESSED_BLOCKED".equals(state)) reason = "PREVIOUSLY_BLOCKED";
        boolean first = "EXPECTED".equals(reason) && prior == null;
        // Never recreate a lost receipt for a previously planned send, including legacy scan-keyed rows.
        if (first && (decisions.find(and(eq("reason", "EXPECTED"), eq("occurrence", occurrence))).first() != null
                || collection("reminder_scans").find(eq("planned", occurrence)).first() != null))
            throw new IllegalStateException("REMINDER_EVIDENCE_MISSING");
        String key = first ? "first:" + occurrence : scan + ":" + user + ":" + ("event".equals(kind) ? "event:" : "") + id;
        decisions.insertOne(new Document("_id", key)
                .append("scan", scan).append("occurrence", occurrence).append("user", user)
                .append(kind, id).append("localDate", date.toString()).append("zone", zone)
                .append("reason", reason).append("observedAt", System.currentTimeMillis()));
        if (first) {
            receipts.insertOne(new Document("_id", occurrence).append("state", "EXPECTED").append("scan", scan).append("localDate", date.toString())
                            .append("zone", zone).append("expectedAt", System.currentTimeMillis()).append("attempted", false));
        }
        return new Decision(occurrence, reason, "ACCEPTED".equals(state));
    }
    // A single explicit follow-up on an accepted birthday notification. Never mutate its receipt.
    public boolean canSnooze(long user, String friend, LocalDate date) {
        return collection("reminder_occurrences").find(and(eq("_id", occurrence(user, friend, date, 0)),
                eq("state", "ACCEPTED"), exists("followUp", false))).first() != null;
    }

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

    // A complete pass already consumed all due snoozes for existing, eligible subjects.
    void closeObsoleteSnoozes(String scan, Instant slot) {
        collection("reminder_occurrences").updateMany(and(eq("followUp", "PENDING"),
                        lte("snoozeAt", slot.toEpochMilli())),
                combine(set("followUp", "DISABLED"), set("followUpScan", scan)));
    }

    public String state(String id) {
        Document d = collection("reminder_occurrences").find(eq("_id", id)).first();
        if (d == null) throw new IllegalStateException("REMINDER_EVIDENCE_MISSING");
        return d.getString("state");
    }
    // The same scan planned these reminders before Telegram rejected its first request.
    // Never touch a claim, an uncertain send, or another scan's pending work.
    int suppressAfterBlock(String scan, long user) {
        var result = collection("reminder_occurrences").updateMany(and(eq("scan", scan),
                        regex("_id", "^" + user + ":"), eq("state", "EXPECTED"), eq("attempted", false)),
                combine(set("state", "SUPPRESSED_BLOCKED"), set("outcomeAt", System.currentTimeMillis())));
        return Math.toIntExact(result.getModifiedCount());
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
