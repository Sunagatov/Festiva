# Import birthdays from an iCalendar file

Status: implemented. Command: `/importics`.

`ImportIcsCommandHandler` implements `StatefulCommandHandler` for
`WAITING_FOR_ICS_FILE`; `CallbackQueryHandler` handles `ICS_CONFIRM` and
`ICS_CANCEL`. This guide describes the implementation rather than the original
v1 proposal.

## Upload and preview

The command requests a calendar document. The upload check accepts `text/*` and
`application/octet-stream` MIME types, or an absent MIME type; it does not enforce
a filename extension. `ImportFileReader` downloads UTF-8 data in memory with a
512 KiB byte limit, at most 10,000 physical lines and 4,096 characters per line.
Unfolded logical lines also have a 4,096-character limit. Imports are rate limited.

IcsBirthdayParser unfolds space/tab continuations and examines at most 1,000 events.
The parser skips cancelled events, calendars marked `METHOD:CANCEL` and metadata
inside nested alarms. Colons inside quoted parameters stay out of property values.
An escaped comma within a category does not start another category. The file reader
strips a leading UTF-8 byte order mark and rejects malformed UTF-8.
It accepts explicit birthday markers (`BDAY`, Google's birthday content type,
or birthday categories), or yearly events with a birthday-like summary. It does
not import every recurring yearly meeting. `SUMMARY` parameters and property
names are case insensitive. Calendar text escapes are decoded once: escaped
commas, semicolons and backslashes are preserved as text, while escaped newlines
become spaces. A literal backslash followed by `n` or `N` remains literal.

`DTSTART` supports date and date-time values; `BDAY` takes precedence
regardless of property order. Invalid birth dates never fall back to an anchor.
The parser checks the entire date or date-time, including the time of day.
It keeps the calendar date as written. A birth year is retained only from a trusted birthday
source when it is after 1900 and before the current year in the user’s time zone. Other dates retain
month/day with an unknown year, avoiding an age inferred from a recurrence anchor.

Entries are converted directly to `Friend` objects, not through synthetic CSV.
Names must be nonblank, at most 100 characters and unique after normalization,
both within the batch and against the user's existing friends. The parser
accepts at most 100 birthdays, and the preview is truncated to the remaining
space under `FriendService.FRIEND_CAP` (100). It displays up to ten preview rows.

## Confirmation and expiry

A valid preview is persisted by `PendingIcsImportService` in MongoDB's
`pending_imports` collection. The conversation moves to
`WAITING_FOR_ICS_CONFIRM`. Confirmation and cancellation require that state, the current preview ID and a nonempty
pending import created less than one hour ago. A missing or future creation timestamp or
an age of exactly one hour is rejected with the existing EN/RU session-expired
message. Continued activity does not extend the preview's lifetime. MongoDB's
one-hour TTL index cleans storage asynchronously; the service independently
checks the deadline before returning the preview. Old buttons cannot import
or clear a replacement preview. Every saved friend counts toward the limit,
including contacts that share a name.

Confirmation rechecks duplicates and capacity, saves permitted friends and
clears state and pending data. The response reports the number saved, or that
none were saved. The bot reads the current list once at confirmation and
attempts each eligible insert once. If MongoDB cannot confirm a write, that
name and slot stay reserved for this batch. The message gives the number of
uncertain saves and directs the user to check /list before trying again. Cancel and `/cancel` clear the pending import without saving it.

## Optional name extraction

When `ai.enabled` is false (the source default), the decoded summary is used.
When enabled, `IcsNameExtractorService` may extract a person's name. The handler
starts at most ten attempts and stops starting attempts after five seconds.
`AiIcsNameExtractorConfig` limits each request to a ten-second timeout, no retries
and 64 completion tokens; the Mongo-backed `AiUsageBudget` also enforces the
configured daily limit across users and restarts. A late request cannot reset a
newer UTC day's counter. An invalid extracted name or provider failure falls back
to the original summary, which still has to pass normal name validation. Production settings and credentials belong to Vault.

## Verification

`IcsBirthdayParserTest` covers parsing, folding, date validity and escape
handling. `ImportIcsCommandHandlerStateTest` covers upload/preview behavior.
`PendingIcsImportServiceTest` covers absolute expiry, the exact one-hour boundary,
missing timestamps and consistent creation time. `CallbackQueryHandlerTest`
checks stale-state rejection and expired pending data with an active session in
both supported languages. `ImportFileReaderTest` covers bounded reads.
