# Feature: Bulk Add Friends

> **Status:** `Stable`
> **Command:** `/addmany`
> **Handlers:** `BulkAddCommandHandler.java`, `BulkAddParser.java`

---

## 1. Overview

Allows a user to add multiple friends at once by either pasting CSV-formatted text or uploading a `.csv` file.
Valid rows can be saved when other rows fail validation. Broken CSV quoting rejects the whole submission before any writes.

---

## 2. User Stories

- As a user, I want to add many friends at once so that I don't have to use `/add` repeatedly.
- As a user, I want to upload a CSV file so that I can prepare my friends list outside of Telegram.
- As a user, I want to get a CSV template so that I know the correct format.
- As a user, I want to see which lines failed and why so that I can fix and retry them.

---

## 3. Functional Requirements

1. The user can paste text, upload a CSV file, request a template or switch to calendar import.
2. Input format per line: `Name,DD.MM.YYYY` or `Name,DD.MM.YYYY,RELATIONSHIP`.
3. A header row (`name,birthday,...`) is automatically detected and skipped.
4. Maximum **50 entries** per submission (`BulkAddParser.MAX_ENTRIES`). The bot warns when it skips additional entries.
5. Valid entries are saved even when some lines contain errors (partial success).
6. Total friends after import must not exceed the cap of **100**. Excess valid entries are truncated; a warning is added to the response.
7. Relationship field is optional. If blank, friend is saved without a relationship.
8. If relationship value is unrecognised, the row is rejected with a localized error.
9. Duplicate names within the same batch are rejected per duplicate line.
10. Names already existing in the user's friend list are rejected.
11. CSV validation loads existing names once. Saving rechecks the current list once for the whole batch. Each row still has its own insert. An unconfirmed write reserves a slot for the rest of that batch. Check /list before trying that row again.
12. Processing a batch clears the state. An unreadable file, rate limit or empty input leaves the upload prompt active.

---

## 4. Non-Functional Requirements

- **i18n:** All messages must exist in `messages_en.properties` and `messages_ru.properties`.
- **Date format** accepts DD.MM.YYYY, DD.MM or DD.MM. with a trailing dot. A trailing dot also allows single-digit days and months. Yearless leap days are supported.
- **Relationship format:** Must match `Relationship` enum name exactly (case-insensitive, e.g. `FRIEND`, `friend`).
- **File constraints** allow text types, application/octet-stream or no MIME type. The shared reader enforces 512 KiB, 10,000 lines and 4,096 characters per line.
- **Encoding** must be valid UTF-8. The reader strips a leading byte order mark.
- **CSV quoting:** Quoted names (`"Alice"`) are supported; double-quote escaping (`""`) inside quoted names is handled.
- **Name limits:** Max 100 characters, must not be blank.

---

## 5. Bot Flow

### Happy Path — Paste Text

```
User sends: /addmany
  → Bot: "How would you like to add friends?" + [📋 Paste text] [📥 Get CSV template] [message key: bulk_add_choose]

User taps: "📋 Paste text"
  → State: WAITING_FOR_BULK_ADD
  → Bot: "📋 Bulk add friends — send one friend per line: Name,DD.MM.YYYY" [message key: bulk_add_prompt]

User sends:
  Alice,15.03.1990
  Bob,22.07.1985,FRIEND

  → Parser validates all lines
  → Valid friends saved to DB
  → State: IDLE
  → Bot: "✅ Added 2 friend(s) successfully." [message key: bulk_add_success]
```

### Happy Path — CSV File

```
User sends: /addmany
  → Bot: "How would you like to add friends?" + [📋 Paste text] [📥 Get CSV template]

User taps: "📥 Get CSV template"
  → Bot sends file: friends_template.csv with caption [message key: bulk_add_csv_caption]

User fills in the file and uploads it back
  → The upload prompt is already active.
  → Same processing as paste text
```

### Partial Success

```
User sends 3 lines, 1 has an invalid date:
  → 2 friends saved
  → Bot: "✅ Added 2 friend(s)." + "⚠️ Errors in 1 line(s): • Line 2 (Bob): invalid date..."
```

---

## 6. Edge Cases & Alternative Flows

| Scenario | Trigger | Bot Response (message key) |
|---|---|---|
| No valid entries, no data at all | Empty message or only blank lines | `bulk_error_no_data` |
| All lines have errors | Every line fails validation | `bulk_add_errors` only (no success message) |
| Over 50 entries submitted | More than 50 non-blank lines | `bulk_error_too_many` warning added; first 50 processed |
| Friend cap would be exceeded | Valid entries + existing > 100 | `bulk_cap_exceeded` warning; only allowed entries saved |
| File with unsupported MIME type | e.g. PDF uploaded | `bulk_add_file_invalid` |
| File too large | File > 512 KiB | `bulk_add_file_invalid` |
| File download fails | Network/Telegram API error | `bulk_add_file_invalid` |
| Malformed CSV quoting | Unterminated quoted field | `bulk_invalid_csv` and no writes |
| Unknown relationship value | e.g. `BESTIE` | Row rejected with `bulk_error_relationship_invalid` |
| Duplicate name in batch | Same name appears twice in submission | `bulk_error_duplicate` for second occurrence |
| Name already exists in DB | Name matches existing friend (case-insensitive) | `bulk_error_exists` |
| Blank name | Empty first column | `bulk_error_name_empty` |
| Name too long | Name > 100 chars | `bulk_error_name_long` |
| Invalid date format | Unsupported or impossible date | `bulk_error_date_invalid` |
| Future date | Date is after today | `bulk_error_date_future` |

---

## 7. State Transitions

| From State | Event | To State |
|---|---|---|
| `IDLE` | `/addmany` command | `WAITING_FOR_BULK_ADD` |
| Any | `BULK_PASTE` or `BULK_CSV` | `WAITING_FOR_BULK_ADD` |
| `WAITING_FOR_BULK_ADD` | Batch processed | `IDLE` |
| Any | `/cancel` | `IDLE` |

> States are defined in `BotState.java`

---

## 8. Acceptance Criteria

- [ ] Given the user has fewer than 100 friends, when `/addmany` is sent, then bot shows the choice keyboard.
- [ ] Given the user taps "Paste text", then state changes to `WAITING_FOR_BULK_ADD` and bot shows the prompt.
- [ ] Given the user taps "Get CSV template", then bot sends `friends_template.csv` and shows the upload prompt.
- [ ] Given valid pasted text with 2 entries, when submitted, then both friends are saved and bot replies with `bulk_add_success`.
- [ ] Given a CSV file is uploaded while in `WAITING_FOR_BULK_ADD`, then it is processed identically to pasted text.
- [ ] Given one line is invalid and one is valid, when submitted, then the valid friend is saved and bot shows both success and error messages.
- [ ] Given all lines are invalid, when submitted, then no friends are saved and bot shows only `bulk_add_errors`.
- [ ] Given more than 50 lines, when submitted, then only the first 50 are processed and a `bulk_error_too_many` warning is shown.
- [ ] Given adding valid entries would exceed 100 friends, then only the allowed number are saved and `bulk_cap_exceeded` warning is shown.
- [ ] Given a PDF file is uploaded, then bot replies with `bulk_add_file_invalid`.
- [ ] Given `/cancel` is sent while in `WAITING_FOR_BULK_ADD`, then state is cleared.

---

## 9. Data Model

| Field | Type | Required | Notes |
|---|---|---|---|
| `id` | `String` | ✅ | MongoDB auto-generated `_id` |
| `telegramUserId` | `long` | ✅ | Scopes the friend to its owner |
| `name` | `String` | ✅ | Max 100 chars. Imports reject existing names case-insensitively. |
| `birthMonth`, `birthDay` | `int` | ✅ | Valid month and day |
| `birthYear` | `Integer` | ❌ | Known dates cannot be in the future |
| `relationship` | `Relationship` | ❌ | Enum, nullable. Matched case-insensitively from CSV column 3 |
| `notifyEnabled` | `boolean` | ✅ | Defaults to `true` |

> Collection: `friends` in MongoDB.

---

## 10. Security & Privacy

- **Ownership:** All queries are scoped by `telegramUserId` — users can only access their own friends.
- **Deletion:** All friend records for a user are removed on `/deleteaccount`.
- **Exposure:** `telegramUserId` must not appear in user-facing messages or bot responses.
- **File download:** The bot downloads uploaded files via the Telegram Bot API using the bot token in the URL — the token must never be logged.

---

## 11. Metrics & Observability

| Event | Log Level | Key Fields |
|---|---|---|
| `bulk_add_completed` | INFO | Submitted, parsed, added, rejected and error counts |
| `bulk_add_template_send_failed` | WARN | — |
| `bulk_add_file_download_failed` | WARN | — |

---

## 12. Known Limitations

- The 50-entry limit is hardcoded in `BulkAddParser.MAX_ENTRIES` — not configurable.
- Friend cap (100) is hardcoded in `FriendService.FRIEND_CAP` — not configurable.

---

## 13. Error Messages

The EN and RU message bundles are authoritative for the wording. Section 6
maps validation and upload failures to message keys. Unknown relationships
reject the row. A malformed CSV file cannot be attributed to a single row.

---

## 14. Relationships to Other Features

- Affects: `/list`, `/today`, `/upcomingbirthdays`, `/jubilee`, `/stats`, `/export`, birthday reminders
- Shares friend cap logic with: `add-friend`
- Inverse of: `export` (export produces the same CSV format that bulk-add consumes)

---

## 15. Out of Scope

- Adding a single friend interactively → see `add-friend` feature
- Editing existing friends via CSV upload (import is additive only, no updates)
- Deleting friends via CSV

---

## 16. Open Questions

- [ ] Should the 50-entry limit be configurable via environment variable?

---

## 17. Testing Notes

| Test Class | What's Covered |
|---|---|
| `BulkAddCommandHandlerTest.java` | Text and file input, upload size boundaries, empty input, header-only CSV, valid entries saved, partial success, friend cap enforcement, RU language |
| `BulkAddParserTest.java` | All validation rules: blank name, name too long, duplicate in batch, existing name, invalid date format, future date, missing comma, over-limit entries, relationship parsing, unknown relationship, mixed valid/invalid rows, RU errors |

**Not covered by tests:**
- Unsupported MIME type and Telegram download failures
- `sendCsvTemplate` success path

---

## 18. Changelog

| Date | Change |
|---|---|
| 2025-07-14 | Initial spec created |
