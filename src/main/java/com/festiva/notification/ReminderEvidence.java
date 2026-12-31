package com.festiva.notification;

import com.mongodb.client.MongoDatabase;
import org.bson.Document;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Projections.include;

/** The private bot endpoint and the isolated restore reader use the same integrity checks. */
public record ReminderEvidence(long missing, long unresolved, long accepted, long occurrences, long blocked,
                               long skipped, long unresolvedScans, long blockedScans) {
    private static final Set<String> OUTCOMES = Set.of("ACCEPTED", "BLOCKED", "FAILED", "UNKNOWN");

    public static ReminderEvidence inspect(MongoDatabase db) {
        long now = System.currentTimeMillis();
        Map<String, Document> receipts = new HashMap<>();
        Set<String> originalDecisions = new HashSet<>();
        Map<String, Set<String>> byScan = new HashMap<>();
        long missing = 0;
        long accepted = 0;
        long blocked = 0;
        long skipped = 0;
        long unresolvedScans = 0;
        long blockedScans = 0;
        for (var receipt : db.getCollection("reminder_occurrences").find()) {
            receipts.put(receipt.getString("_id"), receipt);
            if (!validReceipt(receipt, now)) missing++;
            if ("ACCEPTED".equals(receipt.get("state"))) accepted++;
            if ("BLOCKED".equals(receipt.get("state"))) blocked++;
            if ("SUPPRESSED_BLOCKED".equals(receipt.get("state"))) skipped++;
        }

        for (var decision : db.getCollection("reminder_decisions").find(eq("reason", "EXPECTED"))) {
            String occurrence = decision.getString("occurrence");
            String scan = decision.getString("scan");
            if (!byScan.computeIfAbsent(scan, ignored -> new HashSet<>()).add(occurrence)) missing++;
            var receipt = receipts.get(occurrence);
            if (receipt == null || !validLocalTime(decision) || !validTime(decision, "observedAt", now)) {
                missing++;
            } else if (scan != null && scan.equals(receipt.get("scan"))) {
                originalDecisions.add(occurrence);
                if (!decision.get("zone").equals(receipt.get("zone"))
                        || !decision.get("localDate").equals(receipt.get("localDate"))) missing++;
            }
        }
        for (var entry : receipts.entrySet()) {
            if (!originalDecisions.contains(entry.getKey())) missing++;
            if ("DISPATCHED".equals(entry.getValue().get("followUp"))
                    && !receipts.containsKey(entry.getKey() + ":snooze")) missing++;
        }

        // A quiet scan has no per-reminder rows. Check its neighbours as well as its summary.
        Map<Long, Boolean> scheduled = new HashMap<>();
        long firstTick = Long.MAX_VALUE;
        for (var scan : db.getCollection("reminder_scans").find()
                .projection(include("state", "expected", "accepted", "startedAt", "completedAt", "failures", "planned",
                        "trigger", "tickAt", "coverageGap", "reconciled", "unavailable"))) {
            if ("scheduled".equals(scan.get("trigger"))) {
                long tick = time(scan, "tickAt");
                if (tick <= 0 || tick % ReminderJournal.SLOT_MILLIS != 0 || tick > time(scan, "startedAt")) missing++;
                firstTick = Math.min(firstTick, tick);
                scheduled.merge(tick, Boolean.TRUE.equals(scan.get("coverageGap")), Boolean::logicalOr);
            }
            var planned = byScan.remove(scan.getString("_id"));
            if (!validTime(scan, "startedAt", now)) missing++;
            if ("RUNNING".equals(scan.get("state"))) continue;
            if (planned == null) planned = Set.of();
            if (!receipts.keySet().containsAll(planned)) continue; // Missing receipt counted with the decision.
            var delivery = tally(scan.getString("_id"), planned, receipts);
            boolean consistent = validSummary(scan, planned, delivery, now);
            if (!consistent) missing++;
            if ("FAILED".equals(scan.get("state")) && !Boolean.TRUE.equals(scan.get("reconciled"))) {
                if (consistent && delivery.explainsLegacyFailure(scan, planned.size())) blockedScans++;
                else unresolvedScans++;
            }
        }
        for (var slot : scheduled.entrySet()) {
            long tick = slot.getKey();
            // A recorded gap has its own reconciliation status. A lost summary has none.
            if (tick != firstTick && !slot.getValue() && !scheduled.containsKey(tick - ReminderJournal.SLOT_MILLIS))
                missing++;
        }
        return new ReminderEvidence(missing + byScan.size(), receipts.size() - accepted - blocked - skipped,
                accepted, receipts.size(), blocked, skipped, unresolvedScans, blockedScans);
    }

    private record Tally(int accepted, int blocked, int skipped, boolean consistent) {
        boolean explainsLegacyFailure(Document scan, int total) {
            // Before access tracking, each confirmed 403 counted as a failed delivery.
            // Never forgive a second failure, a missing receipt or a gap on its account.
            return consistent && !scan.containsKey("unavailable") && Boolean.FALSE.equals(scan.get("coverageGap"))
                    && blocked > 0 && skipped == 0 && accepted + blocked == total
                    && Integer.valueOf(blocked).equals(scan.get("failures"));
        }
    }

    private static Tally tally(String scan, Set<String> ids, Map<String, Document> receipts) {
        int accepted = 0;
        int skipped = 0;
        int blocked = 0;
        var blockedUsers = new HashSet<String>();
        var skippedUsers = new HashSet<String>();
        for (String id : ids) {
            var receipt = receipts.get(id);
            String state = receipt.getString("state");
            if ("ACCEPTED".equals(state)) accepted++;
            if (!"BLOCKED".equals(state) && !"SUPPRESSED_BLOCKED".equals(state)) continue;
            int separator = id.indexOf(':');
            if (!scan.equals(receipt.get("scan")) || separator < 1) return new Tally(0, 0, 0, false);
            String owner = id.substring(0, separator);
            if ("BLOCKED".equals(state)) {
                blocked++;
                blockedUsers.add(owner);
            } else {
                skipped++;
                skippedUsers.add(owner);
            }
        }
        return new Tally(accepted, blocked, skipped, blockedUsers.containsAll(skippedUsers));
    }

    private static boolean validSummary(Document scan, Set<String> planned, Tally delivery, long now) {
        int total = planned.size();
        if (scan.containsKey("planned") && (!(scan.get("planned") instanceof java.util.List<?> ids)
                || ids.size() != total || !new HashSet<>(ids).equals(planned))) return false;
        if (!delivery.consistent || !validTime(scan, "completedAt", now)
                || time(scan, "completedAt") < time(scan, "startedAt")
                || !Integer.valueOf(total).equals(scan.get("expected"))
                || !(scan.get("accepted") instanceof Integer count) || count < 0 || count > total) return false;
        if ("FAILED".equals(scan.get("state"))) return count == delivery.accepted;
        int unavailable = delivery.blocked + delivery.skipped;
        return "SUCCESS".equals(scan.get("state")) && count == delivery.accepted && count + unavailable == total
                && Integer.valueOf(unavailable).equals(scan.getOrDefault("unavailable", 0))
                && Integer.valueOf(0).equals(scan.get("failures"));
    }

    private static boolean validLocalTime(Document row) {
        if (!(row.get("localDate") instanceof String date) || !(row.get("zone") instanceof String zone)) return false;
        try {
            LocalDate.parse(date);
            ZoneId.of(zone);
            return true;
        } catch (DateTimeException invalid) {
            return false;
        }
    }

    private static boolean validReceipt(Document row, long now) {
        if (!validTime(row, "expectedAt", now) || !(row.get("state") instanceof String state)) return false;
        if ("SUPPRESSED_BLOCKED".equals(state)) return Boolean.FALSE.equals(row.get("attempted"))
                && !row.containsKey("attemptedAt") && validTime(row, "outcomeAt", now)
                && time(row, "outcomeAt") >= time(row, "expectedAt");
        if ("EXPECTED".equals(state)) return Boolean.FALSE.equals(row.get("attempted"))
                && !row.containsKey("attemptedAt") && !row.containsKey("outcomeAt");
        if (!Boolean.TRUE.equals(row.get("attempted")) || !validTime(row, "attemptedAt", now)
                || time(row, "attemptedAt") < time(row, "expectedAt")) return false;
        if ("SENDING".equals(state)) return !row.containsKey("outcomeAt");
        return OUTCOMES.contains(state) && validTime(row, "outcomeAt", now)
                && time(row, "outcomeAt") >= time(row, "attemptedAt");
    }

    private static long time(Document row, String key) {
        return row.get(key) instanceof Long millis ? millis : 0;
    }

    private static boolean validTime(Document row, String key, long now) {
        long millis = time(row, key);
        return millis > 0 && millis <= now;
    }
}
