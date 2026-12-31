# Festiva domain and state invariants

## Core domain object: Friend

A `Friend` is user-scoped birthday data.

Important fields:

- `telegramUserId`
- `name`
- `normalizedName`
- `birthYear` (nullable)
- `birthMonth`
- `birthDay`
- `notifyEnabled`
- `relationship`

## Friend invariants

- name cannot be blank
- name max length is 100
- interactive adds allow namesakes with distinct birthdays. Imports deduplicate by normalized name
- birthdays may be:
  - full date with year
  - month/day only, year unknown
- invalid dates must be rejected
- leap-day birthdays require careful next-birthday logic

## What unknown year means

If `birthYear == null`, the bot still tracks the birthday by month/day.

Consequences:

- age cannot be calculated
- “next age” cannot be shown
- reminder and month browsing still work

Do not silently convert unknown-year birthdays into full dates.

## Persistence-related rules

The unique index covers the owner and stored name key. Interactive adds
distinguish namesakes by birthday. A matching month and day conflicts if either
year is unknown or both years match. Use the owner and friend ID for edits and
deletion. Compare normalized display names for imports, which count every
existing record toward capacity even when names match.

Friend edits match both the stored ID and the Telegram owner in the MongoDB
write. Use field updates without upsert. Keep each display name and its unique
key consistent, including the birthday suffix on namesakes. A missing target
expires the action. A database failure must never produce a success message.

When changing name-related behavior, preserve:
- trimming
- normalization
- duplicate checks
- duplicate-key error handling

## User preferences

`UserPreference` stores long-lived per-user settings:

- language
- notify hour
- timezone
- last notified date

These settings affect reminders and language behavior.

Each preference mutation uses an atomic field update with insert-only defaults.
The settings worker and reminder scheduler run independently; neither may save a
whole stale preference snapshot over the other's setting or completion marker.

## Conversational / session state

`BotState` includes:

- `IDLE`
- `WAITING_FOR_EVENT`
- `WAITING_FOR_QUICK_CONFIRM`
- `WAITING_FOR_NOTE`
- `WAITING_FOR_USERNAME`
- `WAITING_FOR_ADD_FRIEND_NAME`
- `WAITING_FOR_ADD_FRIEND_DATE`
- `WAITING_FOR_ADD_FRIEND_RELATIONSHIP`
- `WAITING_FOR_ADD_CUSTOM_RELATIONSHIP`
- `WAITING_FOR_EDIT_CUSTOM_RELATIONSHIP`
- `WAITING_FOR_REMOVE_CONFIRM`
- `WAITING_FOR_EDIT_NAME`
- `WAITING_FOR_EDIT_DATE`
- `WAITING_FOR_SEARCH`
- `WAITING_FOR_CITY`
- `WAITING_FOR_BULK_ADD`
- `WAITING_FOR_EDIT_RELATIONSHIP`
- `WAITING_FOR_ICS_FILE`
- `WAITING_FOR_ICS_CONFIRM`

## UserStateService rules

`UserStateService` manages
- short-lived conversation state
- cleanup of friend workflows and pending ICS imports

UserPreferenceService owns persistent preferences. A failed session write evicts
the local copy. The next interaction reads the stored state before continuing.

Conversation and friend workflow documents expire one hour after their last
saved change. Check the timestamp on every access, including cache hits.
Reading a prompt must not renew it. Missing or future timestamps cannot
authorize a pending edit. MongoDB TTL cleanup may lag behind these checks.

CommandRouter resets the conversation before dispatching a recognized
navigation command. Inline shortcuts that map to commands use the same router.
Avoid resetting state again in the rendering handler. The callback handler
checks the private chat owner before reading preferences or changing state.

Be careful with:

- clearing state after success/cancel/error
- keeping language and settings persistent
- expiring stale sessions
- deleting pending ICS import data during state reset

Account, friend and personal-date removal share one outstanding confirmation
per user. A single-use token binds the buttons to that prompt and target.
Restarting or replacing the session invalidates the prompt.

An uncached confirmation from another message must not cancel the active
prompt. Persisted quick-add and ICS previews can still be confirmed after
restart when their token, state and lifetime are valid.
ICS confirmation and cancellation require the matching preview ID.
Pending ICS previews expire one hour after creation, even when continued activity
keeps the conversational state cached. Confirmation checks the stored creation
time; MongoDB's asynchronous TTL deletion is storage cleanup, not authorization
to import an expired preview. Records without a creation time are rejected.

## Reminder invariants

The reminder scheduler checks every 15 minutes in UTC and sends at the selected
local hour boundary. This covers current IANA offsets ending in :30 or :45 as
well as whole hours. Scheduled checks at other local minutes do not send; an
enabled startup catch-up retains the existing selected-hour window.

Decision inputs:

- user timezone
- user notify hour
- last notified date
- `friend.isNotifyEnabled()`
- next birthday relative to the user's local date

Do not compare reminder dates using server-local assumptions.

## Callback safety rules

Inline callback data is user input in compact string form.

Always preserve:

- parse validation
- invalid-value handling
- session-expired behavior
- bounds checks for pages and hours
- timezone validation
- ownership checks for mutable actions

### Reminder evidence

A scheduled scan uses the same 15-minute UTC slot for coverage and local scheduling.
Keep actual start and completion times separate. Birthdays and holidays move a
skipped local hour forward and choose the first repeated hour. Snoozes remain
independent. Keep one scan summary with skip counts and planned occurrence keys.
Only due reminders and meaningful suppressions need detailed decisions. A quiet
history can have no decisions. Existing negative decisions remain readable.
A missing prior receipt must block a new attempt. Keep the original claim and
outcome, including uncertain sends. Provider acceptance cannot prove a human read.
The bot evidence endpoint and isolated recovery reader use ReminderEvidence.

A confirmed recipient block pauses future reminders across restarts without
changing interval selections. Only fresh private activity or an unblock can
resume them. Keep BLOCKED and same-scan SUPPRESSED_BLOCKED receipts distinct
from acceptance, uncertain sends and technical failures. See
[delivery rules](../features/birthday-reminders.md#blocked-private-chats).
