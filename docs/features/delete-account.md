# Delete account

`/deleteaccount` and Settings → Data → Delete account open the same confirmation
in the user's private chat. The confirmation explains which records will be
removed and which will remain. Both English and Russian are supported.

## Confirmation

`DeleteAccountCommandHandler` starts a single-use request in
`WAITING_FOR_REMOVE_CONFIRM`. The Yes and No buttons carry the same prompt
token. `CallbackQueryHandler` verifies the owner, action and token before
calling `AccountDeletionService`. Cancelling, starting a new command or
replacing the prompt invalidates the old buttons. A token lasts at most one
hour and expires on restart or session eviction. Older buttons without a token
return the localized session-expired response.

## Data and failure handling

The service removes the owner's friends, preferences (including holidays and
personal dates), pending imports, user session and friend workflow session.
The reminder journal and prior backups remain subject to their own retention.
The bot discards this owner's cached menu paths and search text when the
current confirmation is pressed, before attempting the database changes.
The command offers no undo. After deletion, `/start` starts a fresh account.
A new setup records the private message time so a restart can distinguish
earlier block receipts from a newer rejection.

A Telegram request already in flight can still complete. Its outcome remains
in the journal. Saving the daily marker cannot recreate preferences once the
friends and preferences are gone. This coordination assumes one Festiva process.

The operations run sequentially. A database failure can leave only some
records deleted. The bot reports success only after all operations return.
A new attempt requires a fresh confirmation. Keep user identifiers, names and
confirmation tokens out of logs.

## Verification

`DeleteAccountCommandHandlerTest` and `CallbackQueryHandlerTest` check the
localized keyboard and actions. `FriendCommandTest` exercises replacement,
cancellation, cross-user attempts, successful removal and replay after
account recreation with disposable MongoDB.

## Changelog

| Date | Change |
|---|---|
| 2025-07-14 | Initial spec created |
