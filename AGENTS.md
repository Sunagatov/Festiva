# Festiva Agent Guide

These instructions are for Claude, Codex, Amazon Q / Kiro, Copilot, ChatGPT,
and other AI agents working in this source repository.

## Mission

Work as a targeted code assistant for Festiva, not a broad repo summarizer.

Default behavior: read the smallest useful docs first, preserve Telegram bot
flow semantics, and verify with focused tests.

## Source-Of-Truth Boundary

- This repository owns Festiva application source code, local tests, and
  source-level docs.
- Vault owns production runtime files, deployment, secrets, observability,
  backups, and infra wiring when a local Vault checkout is available.
- Do not copy Vault secrets or deployment procedures into this repo's adapters.

## Vault Context

The sibling `Vault` checkout is the private operations and knowledge-base repo
shared across these pet projects. Use it only when a task needs
production/runtime facts: deployment flow, Docker Compose on the host, systemd or
host setup, SOPS-managed secrets, backups/restores, observability, reverse proxy,
infra inventory, or cross-project operational decisions. Start with Vault's
`AGENTS.md` and follow its routing docs instead of asking where production,
secrets, monitoring, or server-state information lives.

## Minimal Read Order

1. `AGENTS.md`
2. `docs/ai/PROJECT_OVERVIEW.md`
3. `docs/ai/REPO_MAP.md`
4. `docs/ai/CHANGE_IMPACT_GUIDE.md`
5. The smallest relevant source files or feature docs.

Use feature docs under `docs/features/` only when the task touches that flow.
Avoid `target/`, generated outputs, and unrelated handlers.

## Durable Repo Facts

- Java 25, Spring Boot 4, Maven.
- Telegram long-polling bot.
- MongoDB for persistence.
- Optional Kafka metrics.
- Optional AI-assisted ICS name extraction.
- Virtual threads are enabled.
- Bot supports English and Russian.
- `Friend` may have a known year or unknown year.
- Interactive adds allow distinct birthdays for namesakes. Imports still deduplicate by name.
- Reminder scheduler scans every 15 minutes in UTC and applies user timezone, notify hour,
  and `lastNotifiedDate`.

## High-Signal Hotspots

- Telegram update entry point: `src/main/java/com/festiva/bot/BirthdayBot.java`
- Text/document routing: `src/main/java/com/festiva/command/CommandRouter.java`
- Inline callbacks: `src/main/java/com/festiva/bot/CallbackQueryHandler.java`
- Domain validation and persistence: `src/main/java/com/festiva/friend/api/FriendService.java`
- Friend invariants: `src/main/java/com/festiva/friend/entity/Friend.java`
- Session/preferences: `src/main/java/com/festiva/state/UserStateService.java`,
  `src/main/java/com/festiva/user/UserPreference.java`
- Reminders: `src/main/java/com/festiva/notification/BirthdayReminder.java`
- ICS import and AI extraction:
  `src/main/java/com/festiva/command/handler/ImportIcsCommandHandler.java`,
  `src/main/java/com/festiva/ai/IcsNameExtractorService.java`
- Config: `src/main/resources/application.yml`

## AI coding principles

**Choose the simplest correct solution for the current requirement.** Use these
guidelines when writing or reviewing code. Relax any design guideline that makes
the flow harder to follow or maintain. Preserve correctness, security, data
integrity, reliability and the project's mandatory rules.

### Design

Apply KISS, YAGNI and SOLID pragmatically. Keep related decisions together and
separate responsibilities that change independently. Give callers small, stable
contracts that each implementation can honour. Keep business rules independent
of infrastructure where practical. Prefer composition when it simplifies the
design. Avoid dependency cycles. Introduce interfaces, factories, wrappers or
other patterns only when they solve a concrete problem today. Avoid
overengineering for hypothetical future needs.

### Structure

Keep the path from input to result easy to trace. Give each function a clear
purpose. Prefer early returns when they reduce nesting. Split large files or
methods when unrelated concerns obscure the flow. Bring tiny fragments together
when they force readers to jump between files. Remove forwarding methods that
add no meaning. Avoid arbitrary limits on lines, files or parameter counts.

### Naming

Use consistent names that explain purpose. Avoid vague labels such as `data`,
`temp`, `obj`, `helper` and `manager`, obscure abbreviations and redundant
prefixes. Prefer `startDate` and `endDate` over `date1` and `date2`. Use digits in
identifiers only when they carry domain or technical meaning, as in `UTF_8`.

### Encapsulation

Use the narrowest visibility production callers need. Never expose a class,
constructor, method, field or constant solely for tests. Keep test helpers,
fixtures and test infrastructure in test sources, where they may be public.
Prefer immutable values. Minimise shared mutable state and avoid public mutable
fields.

### Reuse

Keep a single source for each business rule. Reuse existing code where the
semantics match. A little duplication is fine when sharing code would couple
unrelated cases or make independent changes harder.

### Errors and side effects

Validate inputs and state early. Handle failures explicitly, preserve useful
context and keep sensitive information out of diagnostics. Never silently
swallow exceptions. Avoid redundant wrapping and exceptions for ordinary
control flow. Account for partial failures. Verify whether an operation already
took effect or is idempotent before retrying it.

### Comments and documentation

Let names and structure explain the steps. Document non-obvious decisions,
constraints and trade-offs. Avoid boilerplate documentation for trivial methods.
Remove stale comments and commented-out code in the changed area. Keep relevant
documentation accurate.

### Tests

Test observable behaviour against requirements. Cover meaningful success,
failure and boundary cases. Add regression tests for bug fixes. Keep tests
deterministic and independent. Avoid excessive mocking and assertions tied to
implementation details. Use integration tests where real infrastructure
behaviour matters. Avoid tests written solely to improve coverage figures.

### Dependencies and performance

Prefer the standard library and existing dependencies for simple tasks.
Consider database calls, network requests, memory use and algorithmic cost.
Optimise for a concrete benefit. Add dependencies, caching, concurrency or
asynchronous execution only when the benefit justifies the complexity.

### Scope

Respect local conventions and preserve behaviour outside the request. Avoid
unrelated refactoring and formatting changes. Remove code the change makes
obsolete. Add compatibility layers or configuration options only for current
needs.

### Required self-review

Before finishing, trace a real use case through the diff.

- Can I remove a file, class, method or abstraction and keep the solution clear?
- Can another developer follow the flow and understand each responsibility
  without extra explanation? Do names convey intent?
- Is anything unnecessarily public? Does every abstraction earn its place?
- Do the tests cover the important edge cases and failure paths?
- Did following a guideline make the solution harder to understand or change?

Choose the simpler equally correct design. In reviews, identify a concrete cost
or risk before suggesting a redesign.

## Hard Rules

1. Do not break EN/RU i18n. If user-visible text changes, check both languages.
2. Preserve Telegram callback data contracts and safe parse/error paths.
3. Preserve per-user ownership checks for edit/remove/toggle actions.
4. Preserve unknown-year birthdays; do not force a birth year.
5. Preserve reminder semantics: timezone, notify hour, last notified date, next
   birthday calculation, and leap-day behavior.
6. Keep logs structured and concise.
7. Do not broaden into unrelated docs, generated files, or every handler unless
   the task explicitly requires architecture-wide work.

## Common Task Routing

- Bug fix: identify the exact failing flow, read the entry point plus direct
  dependencies, check `docs/ai/DOMAIN_AND_STATE.md`, then add or run a focused
  regression test.
- New feature: map command/callback/state/i18n/test impact with
  `docs/ai/CHANGE_IMPACT_GUIDE.md`; keep the first patch narrow.
- Review: start from changed files, then immediate impact neighbors.

## Verification

Use the smallest verification that gives confidence:

```bash
mvn test
```

For narrower changes, run the related test class or targeted Maven test command.
See `docs/ai/VERIFICATION.md`.
