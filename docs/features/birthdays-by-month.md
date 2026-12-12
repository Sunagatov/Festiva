# Feature: Birthdays by month

Status: Stable. Command: `/birthdays`.

## Interactive calendar and filters

Open `/calendar` directly or choose Calendar from More, Friends, This month,
Stats or the month picker. The grid starts on Monday. Each marked date has a
trailing dot and opens the birthdays observed on that date. Today returns to
the current month in the user's timezone. The arrows move one month at a time.
The preview shows up to five entries. List and date views have ten per page.
An unknown year never produces an age. The selected year determines displayed
ages and whether a February 29 birthday appears on February 28 or 29.

Filters are available in Friends, Upcoming, This month, Missed, Milestones,
month results and the calendar. Select any combination of the six picker
categories, pets, other and unspecified. An empty selection includes everyone.
Show applies the draft to the original screen and starts on page one. Back
discards it. Reset clears the filter. Counts reflect the selected date range.

`BV:` callbacks carry only a view, date or sort choice, page and category
bits. They are scoped to the requesting user on each read. Filter settings
are local to the message. No birthday or reminder setting changes while browsing.
The keyboard uses standard Telegram buttons. Weekday and padding buttons are
acknowledged without an edit.

## Picker and callbacks

`BirthdaysCommandHandler` reads only the current user's friends and displays
all twelve localized months in four columns, with counts for nonempty months.
A current-month shortcut is first, the user's current month has a pin marker,
and the More navigation row remains available. Current month/date comes from
`UserDateService.todayFor(userId)`, not an unqualified system date.

`CallbackQueryHandler` delegates month callbacks to
`FriendCallbackService.handleMonth`. Supported callback shapes are:

| Callback | Meaning |
| --- | --- |
| `MONTH_CURRENT` | Resolve the user's current month at click time, first page |
| `MONTH_<1..12>` | Selected month, first page |
| `MONTH_<1..12>_PAGE_<index>` | Zero-based page within that month |

The handler clears an active conversation when month navigation takes over.
It reads the user's friends sorted by day/month, filters by stored birthday
month and displays **ten friends per page**. Page controls retain the selected
month. Requested integer pages are clamped to the available range, including
negative/stale pages. A malformed page/month or out-of-range month returns the
localized month-parse error instead of exposing data or throwing to the user.
A numeric month is retained in pagination callbacks even when the initial
selection was `MONTH_CURRENT`.

## Display and date behavior

The result edits the existing callback message in HTML mode. Cards include an
escaped name, optional localized relationship, stored birthday date and zodiac.
Known-year birthdays show age/status based on the user's local today; future
birthdays show days remaining and next age, while unknown-year birthdays omit
age. The English/Russian resources own the visible wording. A multi-page list
includes the page number and browse navigation.

The month filter uses the stored month/day. A 29 February friend stays in
February. Reminder/date calculations observe 28 February in a non-leap year;
this does not rewrite the stored birthday date printed on a month card.
An empty result returns `BIRTHDAYS_NONE` with the localized month and browse
navigation. Invalid callback values return `MONTH_PARSE_ERROR`.

## Ownership and state

Every friend read is scoped to the callback user's identity. Month browsing
writes no birthday or preference data. It may clear conversation state when
navigation replaces an unfinished workflow. Names are escaped before rendering.
No private names or user identifiers belong in metric labels or public evidence.

## Limits

Pagination navigates within the chosen month; it is not previous/next-month
navigation. Selecting a month queries current data; the picker counts are built
when `/birthdays` is requested and are not a continuously updated subscription.
There is no cross-month list or relationship filter in this feature.

## Existing verification

`BirthdaysCommandHandlerTest` covers picker layout, month counts and language.
`FriendCallbackServiceTest` and `CallbackQueryHandlerTest` cover month filtering,
current-month/empty results and delegation. Pagination, local-date selection and clamping were also checked against the
current implementation. Keep mocked callback checks distinct from a real
private-chat smoke test; this documentation refresh adds no new live delivery
coverage.

History: initial specification 14 July 2025; reconciled with current pagination,
callback ownership and local-date behavior on 10 December 2026 under FV-BL-001.
Git retains the older specification.
