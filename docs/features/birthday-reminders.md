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

Each due reminder receives at most two immediate send attempts. A false return
or retryable runtime exception can use the second attempt. Rendering failures
are recorded as delivery failures. A final failure does not stop later friends
or users, but it makes the scan unsuccessful.

An explicit `RecipientUnavailableException` (for example a blocked bot) stops
further sends to that recipient in this scan without retrying or marking their
day complete. It increments `recipient_unavailable`, separately from ordinary
delivery failures. Other recipients continue; future scans may try that user
again.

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

Logs may contain private correlation identifiers; retain only sanitized aggregate
results in trackers and reports. Do not force reminders or start another
production poller to populate monitoring evidence.

## Delivery guarantees and limits

- The day marker is per user, not a durable per-friend receipt. Partial failures,
  failed completion writes, restarts and repeated local hours can allow duplicate
  sends to friends already processed. Exactly-once delivery is not guaranteed.
- A startup scan, when enabled, uses the current local hour; it does not replay
  all missed hours. Restarting outside the user's selected hour does not catch
  up a missed reminder.
- A successful scan can include a separately counted unavailable recipient.
  Success is not proof all registered users can receive Telegram messages.
- A successful send is not a human read receipt. There is no persistent delivery
  queue, delayed retry schedule or custom interval/per-friend timezone setting.

## Existing verification

`BirthdayReminderTest` covers today/tomorrow/week selection, wrong hour, mute,
deduplication, English/Russian rendering, final failure, immediate retry and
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
