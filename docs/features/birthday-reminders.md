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

A regular scheduled send is eligible only at minute zero of the configured local hour
and when `lastNotifiedDate` differs from the current local date. The other
quarter-hour ticks do not retry or resend within that hour. An enabled startup
scan retains its existing catch-up window anywhere within the selected hour.
The default intervals are the birthday, one day before and seven days before.
The owner's interval selection replaces these defaults. A personal selection
replaces the owner's choice. Muting still takes precedence. Three days and one
calendar month are optional. Subtract the month from the observed birthday and
clamp to the last valid day, so a 31 March birthday has its month reminder on
28 February in a non-leap year. Leap-day
birthdays are observed on 28 February in non-leap years. Unknown-year birthdays
do not acquire an invented age. Message templates support English and Russian;
friend names are HTML-escaped. The card button opens the matching record.

## One same-day follow-up

An accepted reminder on the birthday offers an explicit snooze. The card and
time picker require the day-of interval in the current personal schedule or,
if inherited, the owner's schedule. An old time button rechecks eligibility
before saving. The owner can still cancel a pending follow-up after removing
the day-of interval. The bot shows exact
local times on the next quarter-hour at least one or three hours away, plus
18:00 if still ahead. Only times on the same local day are offered. Choosing a
time writes one pending follow-up on the accepted day-of occurrence. Marking
congratulations complete can cancel it before dispatch. A scheduled tick at or
after the target checks the current birthday, enabled flag and day-of interval.
Only one worker can take the request. The follow-up uses the same journal with a
fixed `:snooze` suffix and never moves the regular daily marker. An interrupted
dispatch needs private reconciliation. Do not create another identity or replay
the delivery. Restore the journal along with friends and user preferences.

## Delivery, retry and completion

Before sending, the scan durably records due reminders and meaningful suppressions,
including local date, timezone and fixed eligibility/suppression reason. Expected occurrences use
`user + friend + birthday occurrence date + lead days` as their stable identity. An atomic
EXPECTED → SENDING claim permits one external attempt. ACCEPTED is recorded only after the
SDK returns a valid Telegram Message ID; it means provider acceptance, not receipt or reading.
The existing day marker remains an additional suppression mechanism.

Transport errors, false returns and unexpected exceptions become UNKNOWN. An interruption or
outcome-write failure leaves SENDING. Neither is automatically reclaimed or resent. Explicit
provider rejection becomes FAILED. These technical failures prevent scan success.
The hourly source may repeat a read-only check. It never retries a reminder.

### Blocked private chats

Only Telegram's explicit recipient-blocked 403 records a BLOCKED attempt. A
private `my_chat_member` change can also pause or resume that user's reminders.
The bot stores the latest access status in `user_preferences.telegramAccess`
with Unix seconds. An earlier update cannot override a later one. A fresh private
message or button interaction resumes future reminders. Group activity cannot.
On polling startup the latest confirmed delivery outcome restores missing block
state for existing accounts. A later acceptance or explicit resume takes precedence.
A new private `/start` that creates an account records Telegram's message
timestamp. A block from before that interaction stays in the journal and
does not pause the new account.

While blocked, the scheduler skips birthdays, holidays and snoozes for that user.
If a block is discovered during delivery, remaining unclaimed reminders for the
same user and scan become SUPPRESSED_BLOCKED with no attempted send. Other users
continue. Neither kind of receipt counts as Telegram acceptance. No old reminder
is replayed on unblock. If a later scan encounters the same blocked occurrence,
it records PREVIOUSLY_BLOCKED without making a new claim or marking the
local day complete. New occurrences are still eligible. A successful scan
accounts for all plans, including
confirmed blocks and skips tied to a block in that same scan.

`lastNotifiedDate` is written only when at least one reminder was due and all
due reminders were sent. No-due scans and partial/final failures do not mark
the user's day complete. A per-user processing or preference-write failure is
isolated, increments `processingFailures` and makes the run unsuccessful.
A top-level database-read failure also leaves the run unsuccessful.

A completed birthday send updates the existing preference. For a legacy owner
without preferences, the bot creates the first marker only if the owner still
has a friend. This protects deletion during an in-flight send.
A failed marker write fails the scan. Already planned holidays can still claim
their own deliveries, and the accepted birthday receipt prevents a replay.

Event reminders use the owner's time zone and an optional separate local hour.
Existing documents with no hour or pause flag inherit the birthday hour and remain
unpaused. Paused events are recorded as disabled during the notification window.
The selected event IDs remain available for browsing. Birthday decisions are independent.
The supported leads are 0, 1, 3, 7 and 14 days. Missing or unsupported timing for
an enabled calendar fails the scan. Valid selected leads can still run. A broken
message template or contact link leaves that batch unattempted and does not
prevent delivery for another target date.

Holiday contact lists show only current friends. If the last page disappears,
browsing returns to the last available page. A selection from a vanished page
expires. On the next valid contact edit, the bot removes links to deleted
friends for that event in the same version-checked preference write.

At a single check, events for the same target date share a Telegram request in
groups of up to eight. Each occurrence keeps its own claim and outcome, and a
previously accepted or unresolved occurrence is never added to another request.
Delivery counters count individual reminders, including those in a shared request.
An interrupted outcome write leaves outstanding claims unresolved.

At the notification time an unknown holiday ID or malformed personal date
counts as a processing failure. Valid events and birthdays for that user
still run. Upcoming lists warn about incomplete results in both languages.
A successful scan requires equal expected and accepted counts, including
previously accepted occurrences. An uncertain provider response never counts
as acceptance.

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
jitter does not create gaps. The bot and isolated reader check the sequence
of retained scheduled ticks. An unexplained interior hole is missing evidence,
even when the lost scan had no deliveries. A recorded gap retains its separate
reconciliation state. The sequence alone cannot detect loss at either edge.
RUNNING records survive interruption. `reminder_decisions`
preserves private per-scan decisions. `reminder_occurrences` preserves expected identities,
claims and outcomes, including whether a provider attempt began. No TTL discards this evidence.
The endpoint counts actual blocks and unattempted skips separately. A historical
FAILED scan is excluded from unresolved failures only when the original plan,
decisions and terminal receipts agree and confirmed blocks explain every failure.
The stored failure stays intact. A coverage gap, incomplete plan, invalid timezone
or technical failure still requires investigation. A later quiet scan cannot
resolve missed work.

The private opt-in Actuator `botevidence` endpoint performs an actual birthday-data/domain read
and exports only aggregate counts, fixed statuses and independent evidence clocks. Vault owns
its exposure and hourly policy. It never polls Telegram, scans birthdays or sends messages.
An empty database is valid. Missing scan/poll evidence remains unknown.

There is no provider idempotency key or Telegram API to query an uncertain send by occurrence.
UNKNOWN/SENDING therefore require private manual reconciliation; they cannot be solved by a
fresh poll, a new identity or an automatic retry. Exactly-once human delivery is not claimed.
The new journal cannot reconstruct deliveries before its deployment. Preserve day markers and
activate without startup catch-up. A missed local hour is flagged as a coverage gap rather than
replayed. A nonexistent local hour moves forward by the daylight-saving gap.
An overlapping hour uses the earlier offset and one occurrence. Missed ticks before the first journal baseline cannot be reconstructed.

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
