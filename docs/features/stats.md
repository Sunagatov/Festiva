# Feature: Stats

> **Status:** `Stable`
> **Command:** `/stats`
> **Handler:** `StatsCommandHandler.java`

---

## Summary

Use `/stats` or choose Statistics from More. The summary shows three values below
the title, in the user's language and timezone.

- Total entries, including pets and records without a relationship.
- Next birthday, with the saved name and a local countdown. Today and tomorrow
  have dedicated labels. An empty list shows a dash.
- Birthdays in the current month, including dates that have already passed.

If several people share the next date, the first matching entry is shown.
February 29 birthdays follow Festiva's February 28 rule in non-leap years.

## Details

Buttons open relationship, month, age and zodiac breakdowns in the same message.
Each count appears in bold beside its label. Empty relationship categories are
hidden. Other and Unspecified remain separate. Back returns to the summary.
List and Milestones open their existing views.

Age statistics exclude pets and unknown years from the mean, median, range and
age bands. People with unknown years are counted separately. Month and zodiac
totals include records without birth years.

## Data and verification

Every request reads only the requesting user's entries. Dynamic names and labels
are HTML-escaped. Viewing statistics does not change birthdays or reminder settings.

`StatsCommandHandlerTest` covers both languages, date wording, ages and group
counts. `FriendCommandTest` exercises navigation and user isolation with disposable
MongoDB and a mocked bot.
