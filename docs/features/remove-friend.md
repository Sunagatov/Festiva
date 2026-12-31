# Feature: Remove Friend

> **Status:** `Stable`
> **Command:** `/remove`
> **Handlers:** `RemoveCommandHandler.java`, `FriendCallbackService.java`

---

## 1. Overview

Allows a user to permanently delete a friend from their list.
The user selects a friend from a paginated list, then confirms or cancels the deletion.
Deletion is irreversible — there is no undo.

---

## 2. User Stories

- As a user, I want to remove a friend so that I stop receiving reminders for them.
- As a user, I want a confirmation step so that I don't accidentally delete a friend.
- As a user, I want to cancel the removal so that I can change my mind safely.

---

## 3. Functional Requirements

1. `/remove` shows a paginated list of friends (10 per page) sorted by day/month.
2. If the friend list is empty, bot shows an empty state with an "➕ Add a friend" button.
3. User selects a friend → bot shows a confirmation prompt with ✅ Yes / ❌ No buttons.
4. On confirm: friend is permanently deleted from DB; state is cleared.
5. On cancel: no deletion occurs; state is cleared.
6. Deletion is by friend `id` (MongoDB `_id`) — safe against stale names.
7. The delete query must match both the friend ID and the caller’s Telegram user ID.

---

## 4. Non-Functional Requirements

- **i18n:** All messages in both `messages_en.properties` and `messages_ru.properties`.
- **Pagination:** 10 friends per page (`FriendPicker.PAGE_SIZE`). Prev/next buttons shown only when needed.
- **Irreversibility:** No soft-delete or undo. Deletion is immediate and permanent.
- Both lookup and deletion require the owner and friend ID.

---

## 5. Bot Flow

### Happy Path

```
User sends: /remove
  → Bot: "Select a friend to remove." + paginated friend list keyboard [message key: select_remove]

User taps: "Alice (15.03.1990)"
  → State: WAITING_FOR_REMOVE_CONFIRM
  → Bot: "Remove Alice? This cannot be undone." + [✅ Yes] [❌ No] [message key: confirm_remove_ask]

User taps: "✅ Yes"
  → Friend deleted from DB
  → State: IDLE
  → Bot: "✅ Alice removed!" [message key: friend_removed]
```

### Cancel Path

```
User taps: "❌ No"
  → No deletion
  → State: IDLE
  → Bot: "❌ Removal cancelled. Your friend list is unchanged." [message key: confirm_remove_cancel]
```

### Empty List

```
User sends: /remove with no friends
  → Bot: "👥 No friends yet." + [➕ Add a friend] button [message key: friends_empty]
```

---

## 6. Edge Cases & Alternative Flows

| Scenario | Trigger | Bot Response (message key) |
|---|---|---|
| No friends | `/remove` with empty list | `friends_empty` + Add button |
| Friend deleted between list and tap | Friend ID not found in DB | `session_expired` |
| Cross-user deletion attempt | Friend's `telegramUserId` ≠ caller | `session_expired` |
| Paginate friend list | > 10 friends | ◀ / ▶ navigation buttons shown |

---

## 7. State Transitions

| From State | Event | To State |
|---|---|---|
| `IDLE` | `/remove` command | `IDLE` (list shown, no state change) |
| `IDLE` | Friend tapped (callback) | `WAITING_FOR_REMOVE_CONFIRM` |
| `WAITING_FOR_REMOVE_CONFIRM` | ✅ Yes tapped | `IDLE` |
| `WAITING_FOR_REMOVE_CONFIRM` | ❌ No tapped | `IDLE` |
| Any | `/cancel` | `IDLE` |

> States are defined in `BotState.java`

---

## 8. Error Messages

| Scenario | Message Key | EN Text |
|---|---|---|
| Empty friend list | `friends_empty` | "👥 **No friends yet.** Use /add to add your first one." |
| Session expired / ownership fail | `session_expired` | "⏰ This action has expired. Please start again with the relevant command." |
| Confirm prompt | `confirm_remove_ask` | "Remove **%s**? This cannot be undone." |
| Removed successfully | `friend_removed` | "✅ **%s** removed! Use /add to add a new friend or /list to view your friends." |
| Removal cancelled | `confirm_remove_cancel` | "❌ Removal cancelled. Your friend list is unchanged. Use /list to view friends or /remove to try again." |

---

## 9. Acceptance Criteria

- [ ] Given the user has friends, when `/remove` is sent, then bot shows a paginated friend list.
- [ ] Given the user has no friends, when `/remove` is sent, then bot shows `friends_empty` with an Add button.
- [ ] Given the user taps a friend, then bot shows `confirm_remove_ask` with Yes/No buttons.
- [ ] Given the user taps Yes, then the friend is deleted and bot shows `friend_removed`.
- [ ] Given the user taps No, then no deletion occurs and bot shows `confirm_remove_cancel`.
- [ ] Given the friend was deleted between list display and confirmation, then bot shows `session_expired`.
- [ ] Given a crafted callback with another user's friend ID, then bot shows `session_expired` (ownership check).
- [ ] Given more than 10 friends, then pagination buttons are shown.
- [ ] Given `/cancel` is sent at any step, then state is cleared.
- [ ] Given the user's language is RU, then all messages are in Russian.

---

## Data model and confirmation safety

`FriendCallbackService` looks up the selected friend by owner and ID. The
confirmation includes the name and birthday so namesakes can be distinguished.
The Yes and No buttons carry the ID and a one-time token for the active
removal request. Cancelling or replacing it invalidates the earlier buttons.
Old prompts without a token expire. Confirmation consumes the request and
uses one owner-scoped MongoDB find-and-remove operation. Only the request
that removed the document can report success. A missing match expires.

Deletion has no undo. The operation clears the conversation state and leaves
other friends intact. Never log names, user IDs or confirmation tokens.

## Verification

`RemoveCommandHandlerTest` covers the selection screen.
`FriendCallbackServiceTest`, `FriendServiceIntegrationTest` and
`FriendCommandTest` cover selection, owner checks, deletion by ID, namesakes,
cancellation and stale confirmations during another workflow.

## Changelog

| Date | Change |
|---|---|
| 2025-07-14 | Initial spec created |
