# Feature: Stats

> **Status:** `Stable`
> **Command:** `/stats`
> **Handler:** `StatsCommandHandler.java`

---

## 1. Overview

Shows a summary of the user's birthday data: total friends, next upcoming birthday, friends with birthdays this calendar month, and upcoming milestone (jubilee) birthdays.

---

## 2. User Stories

- As a user, I want to see a quick summary of my birthday data so that I can get an overview without browsing individual lists.

---

## 3. Functional Requirements

1. `/stats` shows a summary with the following measures:
   - **Total friends** — count of all friends.
   - **Next birthday** — name of the friend with the soonest upcoming birthday, with days remaining (or 🎂 if today).
   - **This month** — count of friends with birthdays in the current calendar month.
   - **Upcoming jubilees** — count of friends whose next age is a multiple of `JUBILEE_INTERVAL` (5).
   - **Calendar-year milestones** count the ages reached during the current local year.
   - **Reminder settings** count enabled and disabled entries.
   - **Missing years** include all records without a birth year.
   - **Relationships** use the same categories as the filter menu. Unspecified is separate from Other.
2. If the user has no friends, next birthday shows `—`.
3. Select By month, By age or Zodiac signs for a text chart. Bars scale to the
   largest count on each chart. Numeric counts are exact. Back opens the summary.
4. Age statistics exclude pets and unknown years from mean, median, range and
   age bands. Unknown years among people are counted separately. Month and zodiac
   distributions include birthdays without a year.
5. All calculations are read-only. No statistics are saved.

---

## 4. Non-Functional Requirements

- **i18n:** All messages in both `messages_en.properties` and `messages_ru.properties`.
- **Jubilee interval:** Hardcoded as `FriendService.JUBILEE_INTERVAL = 5`.
- **"This month"** uses the local date from `UserDateService.todayFor(userId)`.

---

## 5. Bot Flow

```
User sends: /stats
  → Bot fetches all friends
  → Bot: "📊 Your Festiva stats
          👥 Friends: 12
          🎂 Next birthday: Alice (in 3d)
          📅 This month: 2
          🏆 Upcoming jubilees: 1" [message key: stats_header]
```

---

## 6. Edge Cases & Alternative Flows

| Scenario | Trigger | Behaviour |
|---|---|---|
| No friends | Empty friend list | All counts are 0; next birthday shows `—` |
| Birthday today | `daysUntil = 0` | Next birthday shows `Name 🎂` |
| Multiple friends same soonest day | Tie in `daysUntil` | First in stream order wins (not deterministic) |
| Friend turning age 0 | `nextAge = 0` (born today) | Excluded from jubilee count (`nextAge > 0` guard) |

---

## 7. State Transitions

This feature is stateless — no `BotState` changes occur.

---

## 8. Error Messages

No error messages — this feature is read-only with no user input.

| Message Key | EN Text |
|---|---|
| `stats_header` | "📊 **Your Festiva stats** 👥 Friends: **%d** 🎂 Next birthday: %s 📅 This month: **%d** 🏆 Upcoming jubilees: **%d**" |

---

## 9. Acceptance Criteria

- [ ] Given the user has friends, when `/stats` is sent, then total friend count is shown correctly.
- [ ] Given the user has friends, then the friend with the soonest next birthday is shown as "Next birthday".
- [ ] Given a friend's birthday is today, then next birthday shows `Name 🎂`.
- [ ] Given the user has no friends, then next birthday shows `—` and all counts are 0.
- [ ] Given friends with birthdays in the current month, then "This month" count is correct.
- [ ] Given a friend whose next age is a multiple of 5, then jubilee count includes them.
- [ ] Given a friend whose next age is not a multiple of 5, then jubilee count excludes them.
- [ ] Given the user's language is RU, then the message is in Russian.

---

## 10. Data Model

Read-only. No writes.

| Field Read | Notes |
|---|---|
| `birthYear`, `birthMonth`, `birthDay` | Occurrences, milestones, age and zodiac |
| `relationship`, `notifyEnabled` | Group and notification counts |
| `name` | Shown in "Next birthday" field |
| `telegramUserId` | Scopes the query to the current user |

---

## 11. Security & Privacy

- **Ownership:** Friends fetched by `telegramUserId` — users only see their own stats.
- **Deletion:** No data written; nothing to delete.
- **Exposure:** No sensitive fields exposed.

---

## 12. Metrics & Observability

No structured log events for this feature.

---

## 13. Known Limitations

- **Tie-breaking for "Next birthday" is non-deterministic** — if two friends share the same soonest birthday, the one returned depends on stream order (insertion order from DB).
- **Jubilee count includes friends whose birthday has already passed this year** — `getNextAge(today)` returns the age they will turn on their *next* birthday, which could be next year. This is correct behaviour but worth being explicit about.

---

## 14. Relationships to Other Features

- Data source: `add-friend`, `bulk-add`, `edit-friend`
- Jubilee logic shared with: `jubilee` feature
- Affected by: `remove-friend`, `delete-account`

---

## 15. Out of Scope

- Historical stats (e.g. how many birthdays were celebrated last year)
- Stats refresh without re-running `/stats`

---

## 16. Open Questions

- [ ] Should tie-breaking for "Next birthday" be deterministic (e.g. alphabetical by name)?

---

## 17. Testing Notes

| Test Class | What's Covered |
|---|---|
| `StatsCommandHandlerTest.java` | Friend count shown, next birthday name shown, no friends → dash, birthday today → 🎂, RU language |

**Not covered by tests:**
- Tie-breaking for next birthday
- `nextAge = 0` guard (friend born today excluded from jubilee)

---

## 18. Changelog

| Date | Change |
|---|---|
| 2025-07-14 | Initial spec created |
| 2026-12-12 | Added interactive breakdowns, relationship summary, calendar and reminder counts |
