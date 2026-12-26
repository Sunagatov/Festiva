<div align="center">
  <br>
  <h1>🎂 Festiva</h1>
  <p><strong>A Telegram birthday reminder bot — never forget a friend's birthday again.</strong></p>
  <p>
    <a href="https://t.me/festiva_birthday_bot">💬 Open Festiva</a> ·
    <a href="#container-images">📦 Image</a> ·
    <a href="CHANGELOG.md">📋 Changelog</a> ·
    <a href="#-commands">🤖 Commands</a> ·
    <a href="https://t.me/zufarexplainedit">💬 Tech chat</a> ·
    <a href="#-contributing">🤝 Contributing</a> ·
    <a href="https://github.com/Sunagatov/Festiva/issues">🐛 Issues</a>
  </p>

  [![License: CC BY-NC 4.0](https://img.shields.io/badge/license-CC%20BY--NC%204.0-lightgrey.svg)](LICENSE)
  [![GitHub Stars](https://img.shields.io/github/stars/Sunagatov/Festiva)](https://github.com/Sunagatov/Festiva/stargazers)
  [![Contributors](https://img.shields.io/github/contributors/Sunagatov/Festiva)](https://github.com/Sunagatov/Festiva/graphs/contributors)
  <p>
    <a href="https://buymeacoffee.com/lucky_1uck">
      <img src="https://img.shields.io/badge/Support_the_project-FFDD00?style=for-the-badge&amp;logo=buymeacoffee&amp;logoColor=black" alt="Support the project" width="260" height="40">
    </a>
  </p>
</div>

---

## 📅 Set your first reminder

1. Open [Festiva on Telegram](https://t.me/festiva_birthday_bot) and send `/start`.
2. Use `/settings` to choose your time zone, notification hour and reminder intervals.
3. Try `/add Alex 15.03.1995 friend` with a fictional entry. Check the preview before saving, then use `/list` to see the birthday in order.

You can use the hosted bot without building anything. The [quick start](#-quick-start) below is for running your own instance.

---

## Telegram keyboard

Send `/menu` to refresh the keyboard after an update or language change.
**Add** offers a birthday, a personal date, multiple friends or a file import.
**Events** groups monthly birthday browsing, holidays, personal dates, milestones and missed birthdays.
**Friends** opens five cards per page with search, filters and sorting.
**Upcoming** combines birthdays and enabled dates using your local day. Choose today, 7 days or 30 days, then filter by type.
**Settings** contains reminder intervals, time, time zone, language and data controls.
**More** opens statistics, help, bot information and support.

## 🎉 Holidays and personal dates

Open **Events → Configure event alerts** or **Settings → Holidays and personal dates**.
Use `/holidays` to browse dates, see details or link contacts.

1. The first private `/start` offers quick setup to users without existing preferences or friends. Five international holidays are preselected. Continue enables the selected calendars with reminders one day before and on the day. Skip leaves them off. Existing accounts keep their selections.
2. Choose international, Russian, British, family, professional, Orthodox, Muslim or Catholic celebrations. Tap a date to change it immediately or enable or disable the whole group. Shared holidays have one selection across every list. Totals count unique dates by event ID.
3. Pause all event reminders without changing the selections or birthday schedule. Pick any combination of 14, 7, 3 or 1 days before and the day itself. At least one interval is required. Follow the birthday hour or select an independent local hour. Both use the time zone in `/settings`.
4. Under **Add an event**, enter a date such as `14.05.2018 Alex` or `14.05`. Custom events require a name. Newly created dates are selected automatically and respect the pause switch. The year sets the first occurrence and anniversary count. Events repeat annually, with 29 February observed on 28 February in other years.
5. **Details and contacts** opens event cards. Link people explicitly. Only the owner receives reminders. **Upcoming** continues to show selected dates while alerts are paused.

Open **British** to choose UK celebrations, bank holidays across all four nations, or England, Scotland, Wales or Northern Ireland. The regional lists include local observances as well as days off. A weekend celebration and its substitute weekday have separate switches. For example, Boxing Day is on 26 December 2026 and its substitute is on 28 December. Shared events keep one selection when you switch regions. Existing subscriptions do not automatically expand.

Regional rules are checked against the recurring dates in the [GOV.UK calendar](https://www.gov.uk/bank-holidays.json) for 2021–2029. One-off holidays and changes announced later require a catalogue update. The [King’s Birthday Parade](https://www.kbp.army.mod.uk/) uses an estimated second Saturday in June after 2027, marked ≈. Western Easter uses the Gregorian calculation and Orthodox Easter uses the Julian calculation. Islamic dates marked ≈ use the JDK’s Umm al-Qura calendar and may differ from local announcements. No external calendar connection is required.

## 🚀 Quick Start

**📋 Prerequisites:** Java 25, Maven 3.9+, Docker Desktop, Telegram Bot Token (from [@BotFather](https://t.me/BotFather))

```bash
# 1. 📥 Clone
git clone https://github.com/Sunagatov/Festiva.git && cd Festiva

# 2. Create local config from the example
cp .env.example .env

# 3. Edit .env and fill in TELEGRAM_BOT_TOKEN and TELEGRAM_BOT_USERNAME
```

> ⚠️ **Never commit `.env` with real credentials.** It is listed in `.gitignore` — keep it that way.
>
> Use `.env.example` as the template for local development

---

### Option A — IntelliJ + infra in Docker *(recommended for development)*

```bash
# Start only MongoDB
docker compose up -d mongo
```

Then run the app from IntelliJ using the **EnvFile plugin** pointed at `.env`, or from the terminal:

```bash
# Linux / macOS:
set -a && source .env && set +a && mvn spring-boot:run
```

---

### Option B — Everything in Docker

```bash
# Start MongoDB + the bot together
docker compose --profile bot up -d --build
```

```bash
# Optional helpers
docker compose --profile tools up -d mongo-express
```

---

**🧪 Run the tests:**
```bash
mvn test
```
✅ Tests use Testcontainers — Docker must be running.

---

<a name="container-images"></a>

## 📦 Linux AMD64 image

The [v2026.12.15 release](https://github.com/Sunagatov/Festiva/releases/tag/v2026.12.15) includes an `images.lock.json` file with the exact source revision and image digests.

```sh
docker pull ghcr.io/sunagatov/festiva:2026.12.15
```

Set up MongoDB and provide your bot token and username at runtime. Use a separate test bot for local experiments. See [environment variables](#bot-settings) for the complete list.

**GitHub Packages** · [festiva](https://github.com/users/Sunagatov/packages/container/package/festiva)

---

## 🤔 What is this?

Festiva is a Telegram bot that helps you manage and receive birthday reminders for your friends. By default, reminders arrive a week before, a day before and on the birthday. Supports Russian and English, milestone (jubilee) birthday highlights, optional birth year, and month-by-month birthday browsing.

**🔔 Automatic reminders** are checked every 15 minutes in UTC and sent at each user's selected local hour boundary, using their timezone and last notification date.

---

## 🛠️ Tech Stack

| 📂 Category | 🔧 Technology |
|---|---|
| 💻 Language | Java 25 |
| 🏗️ Framework | Spring Boot 4.1.2, Spring Scheduling, Spring Actuator |
| 🗄️ Database | MongoDB, Spring Data MongoDB |
| 📨 Messaging | Apache Kafka (optional metrics) |
| 🤖 Telegram | telegrambots-longpolling + telegrambots-client 9.0 |
| 🧠 AI | LangChain4j + OpenAI-compatible API (optional ICS name extraction) |
| 🧪 Testing | JUnit Jupiter, Mockito, Testcontainers, AssertJ |
| 🚢 Deployment | Docker |

---

## ✨ Features

- 👤 **Birthday cards** open from name buttons in lists, search results and reminders. Add a private note or Telegram username through the card.
- ⚡ **Quick add** accepts a name, date and optional relationship, for example `/add Alex 15.03.1995 friend`. Check the preview before saving.
- 🔔 **Reminder intervals** include one calendar month, seven days, three days, one day and the birthday. Choose defaults in `/settings` or customise one person.
- ⏰ **Remind me later** schedules one additional same-day reminder on a 15-minute boundary. Marking congratulations complete cancels a pending follow-up.
- 🎉 **Milestone highlights** — jubilee birthdays (multiples of 5) are called out specially
- 📅 **Month-by-month browsing** — scroll through birthdays by month
- 🌍 **Bilingual** — full support for 🇬🇧 English and 🇷🇺 Russian
- 👥 **Friend management** — add, edit, remove friends with [129 preset relationship labels](src/main/java/com/festiva/friend/entity/Relationship.java) or a custom label, and birthdays with or without a year
- 📦 **Bulk import** — add many friends at once via pasted text or a CSV/text file
- 🗓️ **ICS import** — import birthdays from Google Calendar `.ics` exports, with optional AI-assisted name cleanup
- 📤 **Export** — download your friends list as a CSV file
- 🔍 **Search** — find friends by name
- 📊 **Stats** — see your birthday statistics
- ⚙️ **Settings** — configure notification hour and timezone
- 🗑️ **Account deletion** — remove all your data

---

## 🤖 Commands

| 🎯 Command | 📝 Description |
|---|---|
| `/start` | Welcome message and command overview |
| `/menu` | Refresh the Telegram keyboard |
| `/help` | Alias for `/menu` |
| [`/more`](src/main/java/com/festiva/command/handler/MoreCommandHandler.java) | Statistics, help, bot information and support |
| `/about` | About Festiva |
| `/supportproject` | Support Festiva through Buy Me a Coffee |
| `/add` | Add a friend with their birthdate |
| `/addmany` | Bulk-add friends via CSV file or paste |
| `/importics` | Import birthdays from Google Calendar (.ics) |
| `/edit` | Edit a friend's name, date, or relationship |
| `/remove` | Remove a friend |
| `/list` | List all friends sorted by birthday |
| `/birthdays` | Browse birthdays by month |
| `/today` | See today's birthdays |
| `/thismonth` | See birthdays in the current month |
| `/upcomingbirthdays` | Birthdays in the next 30 days |
| `/missed` | Birthdays from the previous 60 days |
| `/jubilee` | Upcoming milestone birthdays (multiples of 5) |
| `/search` | Search friends by name |
| `/upcoming` | Birthdays and enabled events in chronological order |
| `/holidays` | Choose holidays, add personal dates and link people to reminders |
| `/stats` | Birthday statistics by relationship, month, age and zodiac sign |
| `/export` | Download friends list as CSV |
| `/settings` | Choose default reminder intervals, notification hour and time zone |
| `/language` | Switch between 🇬🇧 English and 🇷🇺 Russian |
| `/deleteaccount` | Delete all your data |
| `/cancel` | Cancel the current operation |

---

## 📁 Project Structure

```
src/main/java/com/festiva/
├── 🛡️ abuse/          # Per-user and bot-wide limits on updates and imports
├── 🧠 ai/             # Optional ICS name extraction
├── 🤖 bot/            # BirthdayBot, CallbackQueryHandler, sub-handlers
├── 💬 command/
│   └── handler/       # All command handlers (Start, Add, Edit, …)
├── 👥 friend/
│   ├── api/           # FriendService and callback handling
│   ├── entity/        # Friend, Relationship
│   └── repository/    # FriendMongoRepository
├── 🌐 i18n/           # Lang enum, Messages (EN + RU)
├── 📥 importing/      # File reading and pending calendar imports
├── 📊 metrics/        # Kafka metrics sender
├── 🔔 notification/   # Birthday checks, reminder intervals and snoozes
├── 🗂️ state/          # UserStateService, BotState
└── 👤 user/           # UserPreference, UserPreferenceRepository
```

---

<a name="bot-settings"></a>

## ⚙️ Environment Variables

| Variable | Required | Description |
|---|---|---|
| `MONGO_URI` | ✅ | MongoDB connection URI |
| `MONGO_DATABASE_NAME` | ❌ | Defaults to `FestivaDatabase` |
| `TELEGRAM_BOT_TOKEN` | ✅ | Token from @BotFather |
| `TELEGRAM_BOT_USERNAME` | ✅ | Your bot's username |
| `APP_KAFKA_ENABLED` | ❌ | `true` to enable Kafka metrics |
| `KAFKA_BOOTSTRAP_SERVERS` | ❌ | Kafka server (metrics only) |
| `KAFKA_API_KEY` | ❌ | Kafka API key |
| `KAFKA_API_SECRET` | ❌ | Kafka API secret |
| `AI_ENABLED` | ❌ | `true` to enable AI-assisted ICS name extraction |
| `OPENAI_API_KEY` | ❌ | API key for the configured OpenAI-compatible endpoint |
| `AI_BASE_URL` | ❌ | Base URL for the AI API |
| `AI_MODEL_NAME` | ❌ | Model name used for ICS name extraction |
| `AI_DAILY_CALL_LIMIT` | ❌ | Daily limit for AI calls (default 100) |

See [application.yml](src/main/resources/application.yml) for the update and import limits.
Use [`.env.example`](.env.example) for local defaults. Keep your bot token in the ignored local `.env` file.

---

## 📖 Feature Documentation

Each feature has a full spec covering user stories, functional & non-functional requirements, bot flows, state transitions, error messages, acceptance criteria, data model, security, observability, and known limitations.

| Feature | Spec |
|---|---|
| Add Friend | [docs/features/add-friend.md](docs/features/add-friend.md) |
| Bulk Add Friends | [docs/features/bulk-add.md](docs/features/bulk-add.md) |
| Edit Friend | [docs/features/edit-friend.md](docs/features/edit-friend.md) |
| Remove Friend | [docs/features/remove-friend.md](docs/features/remove-friend.md) |
| List Friends | [docs/features/list.md](docs/features/list.md) |
| Search Friends | [docs/features/search.md](docs/features/search.md) |
| Export Friends | [docs/features/export.md](docs/features/export.md) |
| Birthdays by Month | [docs/features/birthdays-by-month.md](docs/features/birthdays-by-month.md) |
| Today's Birthdays | [docs/features/today.md](docs/features/today.md) |
| Upcoming Birthdays | [docs/features/upcoming-birthdays.md](docs/features/upcoming-birthdays.md) |
| Jubilee Birthdays | [docs/features/jubilee.md](docs/features/jubilee.md) |
| Birthday Reminders | [docs/features/birthday-reminders.md](docs/features/birthday-reminders.md) |
| Stats | [docs/features/stats.md](docs/features/stats.md) |
| Settings | [docs/features/settings.md](docs/features/settings.md) |
| Language | [docs/features/language.md](docs/features/language.md) |
| Delete Account | [docs/features/delete-account.md](docs/features/delete-account.md) |
| Import from Google Calendar (.ics) | [docs/features/import-ics.md](docs/features/import-ics.md) |
| Optional Birth Year | [docs/features/optional-birth-year.md](docs/features/optional-birth-year.md) |


---

## 🤝 Contributing

🎉 Contributions are welcome.

| 🎯 Situation | 🚀 Action |
|---|---|
| 🐛 Found a bug | [Open an issue](https://github.com/Sunagatov/Festiva/issues/new) with the `bug` label |
| 💡 Want a feature | Start a [Discussion](https://github.com/Sunagatov/Festiva/discussions) first |
| 👨💻 Ready to code | Browse [open issues](https://github.com/Sunagatov/Festiva/issues) and agree on the scope with a maintainer |
| 🔧 Big change | Comment on the issue before writing code — tickets may have hidden constraints |

---

## 📄 License

📜 [CC BY-NC 4.0](LICENSE) — free for educational and personal use with author attribution. Commercial use requires explicit written permission from the author ([zufar.sunagatov@gmail.com](mailto:zufar.sunagatov@gmail.com)).

---

## 📞 Contact

- 💬 **Telegram community:** [Zufar Explained IT](https://t.me/zufarexplained)
- 👤 **Personal Telegram:** [@lucky_1uck](https://t.me/lucky_1uck)
- 📧 **Email:** [zufar.sunagatov@gmail.com](mailto:zufar.sunagatov@gmail.com)
- 🐛 **Issues:** [GitHub Issues](https://github.com/Sunagatov/Festiva/issues)

❤️
