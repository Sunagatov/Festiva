# Feature: Birthday reminders

Status: Stable. Background job; no user command.

## Current contract

`BirthdayReminder` schedules `checkBirthdays()` every 15 minutes in UTC
(`0 */15 * * * *`). These ticks reach the local hour boundary in all current
IANA zones, including Kolkata, Kathmandu and Chatham.
`festiva.reminder.schedule.enabled` controls scheduled scans;
`festiva.reminder.startup-check.enabled` separately controls the startup scan.
Both default to true in source. Vault owns the installed production values;
do not assume startup catch-up is enabled because the scheduler is enabled.

The scan reads users with friends, their preferences and their friends. Each
user's local date/hour comes from the stored timezone. Missing preferences use
`UserPreference.DEFAULT_TIMEZONE` (UTC), `DEFAULT_LANG` (English) and hour 9.
Invalid/out-of-range hours fall back to 9. A malformed timezone skips that user,
logs `birthday_reminder_timezone_invalid` and makes the run unsuccessful.

A scheduled send is eligible only at minute zero of the configured local hour
and when `lastNotifiedDate` differs from the current local date. The other
quarter-hour ticks do not retry or resend within that hour. An enabled startup
scan retains its existing catch-up window anywhere within the selected hour.
Enabled friends are considered for birthdays exactly today, tomorrow or seven days away. Leap-day
birthdays are observed on 28 February in non-leap years. Unknown-year birthdays
do not acquire an invented age. Message templates support English and Russian;
friend names are HTML-escaped and the bot link uses its public username.

## Delivery, retry and completion

Before sending, the scan durably records private decisions for every friend of an eligible user,
including local date, timezone and fixed eligibility/suppression reason. Expected occurrences use
`user + friend + birthday occurrence date + lead days` as their stable identity. An atomic
EXPECTED → SENDING claim permits one external attempt. ACCEPTED is recorded only after the
SDK returns a valid Telegram Message ID; it means provider acceptance, not receipt or reading.
The existing day marker remains an additional suppression mechanism.

Transport errors, false returns and unexpected exceptions become UNKNOWN. An interruption or
outcome-write failure leaves SENDING. Neither is automatically reclaimed or resent. Explicit
provider rejection becomes FAILED; blocked recipients become BLOCKED and stop later sends to
that user in the scan. All these outcomes prevent full scan success and remain unresolved in
monitoring until privately reconciled with evidence. Remaining expected reminders are visible
as unattempted work. Later users continue. This deliberately replaces the former blind retry.
The hourly source may retry its read-only evaluation once; that never retries a reminder.

`lastNotifiedDate` is written only when at least one reminder was due and all
due reminders were sent. No-due scans and partial/final failures do not mark
the user's day complete. A per-user processing or preference-write failure is
isolated, increments `processingFailures` and makes the run unsuccessful.
A top-level database-read failure also leaves the run unsuccessful.

## Operational signals

`ReminderMetrics` exports:

| Signal | Meaning |
| --- | --- |
| `festiva.reminders.last.completed.seconds` | Completion time of the most recent attempted scan, including failures; zero before the first completion |
| `festiva.reminders.last.success.seconds` | Most recent scan without delivery, timezone or processing failures; zero before the first success |
| `festiva.reminders.runs`, outcome success/failure | Completed scan outcomes |
| `festiva.reminders.deliveries`, outcome success/failure/recipient_unavailable | Aggregate sends and separately counted unavailable recipients |
| `festiva.reminders.duration`, outcome success/failure | Scan duration |

`birthday_reminder_check_completed` records the trigger (`scheduled`, `startup`
or internal `manual`), aggregate user/send/failure counts and duration. It is a
completion log, not by itself proof of success: inspect the failure counts.
An empty successful scan advances the success timestamp. No successful send is
required to prove scheduler activity. Missing telemetry is unknown, not zero
failures or recovery. Vault owns dashboards, alert thresholds and deployment.

Reminder diagnostic output contains only aggregate counts and fixed categories. Detailed
records stay in MongoDB, never metric labels or monitoring state. Do not force reminders or
start a second production poller to populate evidence.

## Durable evidence and limits

`reminder_scans` preserves actual starts/completions, scheduled ticks, failures and gaps in
quarter-hour scheduled coverage. Ticks are normalized to the scheduled boundary so scheduler
jitter does not create gaps. RUNNING records survive interruption. `reminder_decisions`
preserves private per-scan decisions. `reminder_occurrences` preserves expected identities,
claims and outcomes, including whether a provider attempt began. No TTL discards this evidence.
Failed scans remain unresolved until privately reconciled, including failures before the expected
set was fully recorded; a later quiet scan cannot prove missed work was resolved.
Scan success can be quiet; success never includes a final failure or invalid timezone.

The private opt-in Actuator `botevidence` endpoint performs an actual birthday-data/domain read
and exports only aggregate counts, fixed statuses and independent evidence clocks. Vault owns
its exposure and hourly policy. It never polls Telegram, scans birthdays or sends messages.
An empty database is valid. Missing scan/poll evidence remains unknown.

There is no provider idempotency key or Telegram API to query an uncertain send by occurrence.
UNKNOWN/SENDING therefore require private manual reconciliation; they cannot be solved by a
fresh poll, a new identity or an automatic retry. Exactly-once human delivery is not claimed.
The new journal cannot reconstruct deliveries before its deployment. Preserve day markers and
activate without startup catch-up. A missed local hour is flagged as a coverage gap rather than
replayed. DST nonexistent local hours retain existing no-send semantics; repeated local hours
share an occurrence. Missed ticks before the first journal baseline cannot be reconstructed.

## Existing verification

`BirthdayReminderTest` covers today/tomorrow/week selection, wrong hour, mute,
deduplication, English/Russian rendering, final failure, ambiguous-send suppression and
partial failure without completion marking. `BirthdayReminderUnitTest` covers
leap day, blocked-recipient isolation, per-user preference-write failures,
fractional-offset local sends, non-due tick rejection and startup catch-up.
`BirthdayReminderScheduleTest` checks the actual Spring cron against 09:00 in
every runtime IANA zone in both January and July.
`ReminderMetricsTest` covers empty successful scans, failed database reads,
failed deliveries and export of the unavailable-recipient counter before use.
These are mocked/disposable-database checks, not a live Telegram delivery test.

History: initial specification 14 July 2025; reconciled with current source on
10 December 2026 under FV-BL-001. Older no-retry/unconditional-day-marker text
is superseded by this contract; Git preserves its history.

`ReminderJournalTest` exercises real disposable MongoDB claims, interrupted work, partial failure,
restart deduplication, quiet scans, read failure/recovery, invalid timezones, autumn DST overlap
and native dump/restore. Restore opens birthday data and preserves accepted deduplication state;
it creates no bot, publisher, AI client or outbound sender. Production backups remain unverified.
