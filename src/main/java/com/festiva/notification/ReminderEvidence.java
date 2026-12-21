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
public record ReminderEvidence(long missing, long unresolved, long accepted, long occurrences, long blocked) {
    private static final Set<String> OUTCOMES = Set.of("ACCEPTED", "BLOCKED", "FAILED", "UNKNOWN");

    public static ReminderEvidence inspect(MongoDatabase db) {
        long now = System.currentTimeMillis();
        Map<String, Document> receipts = new HashMap<>();
        Set<String> originalDecisions = new HashSet<>();
        Map<String, Set<String>> byScan = new HashMap<>();
        long missing = 0;
        long accepted = 0;
        long blocked = 0;
        for (var receipt : db.getCollection("reminder_occurrences").find()) {
            receipts.put(receipt.getString("_id"), receipt);
            if (!validReceipt(receipt, now)) missing++;
            if ("ACCEPTED".equals(receipt.get("state"))) accepted++;
            if ("BLOCKED".equals(receipt.get("state"))) blocked++;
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

        for (var scan : db.getCollection("reminder_scans").find()
                .projection(include("state", "expected", "accepted", "startedAt", "completedAt", "failures", "planned"))) {
            Set<String> planned = byScan.remove(scan.getString("_id"));
            if (!validTime(scan, "startedAt", now)) missing++;
            if ("RUNNING".equals(scan.get("state"))) continue;
            int total = planned == null ? 0 : planned.size();
            boolean matchesPlan = !scan.containsKey("planned") || (scan.get("planned") instanceof java.util.List<?> ids
                    && ids.size() == total && (total == 0 || new HashSet<>(ids).equals(planned)));
            if (planned != null && "SUCCESS".equals(scan.get("state"))) {
                for (String id : planned) {
                    var receipt = receipts.get(id);
                    if (receipt != null && !"ACCEPTED".equals(receipt.get("state"))) missing++;
                }
            }
            if (!matchesPlan || !validTime(scan, "completedAt", now) || time(scan, "completedAt") < time(scan, "startedAt")
                    || !Integer.valueOf(total).equals(scan.get("expected"))
                    || !(scan.get("accepted") instanceof Integer count) || count < 0 || count > total
                    || !("FAILED".equals(scan.get("state")) || ("SUCCESS".equals(scan.get("state"))
                        && count == total && Integer.valueOf(0).equals(scan.get("failures"))))) missing++;
        }
        return new ReminderEvidence(missing + byScan.size(), receipts.size() - accepted, accepted, receipts.size(), blocked);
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
