# Telegram polling health

The existing TelegramBots poller reports numeric operational signals through
Micrometer. A successful empty `getUpdates` response refreshes the heartbeat,
even when no messages arrive. No extra poller, Telegram message or API request is
created for monitoring.

- `festiva.telegram.poll.last.success.seconds`: UTC time of the last successful
  SDK polling cycle; zero until the first success.
- `festiva.telegram.poll.last.completed.seconds`: UTC time of the last success
  or retryable failure.
- `festiva.telegram.poll.failures`: cumulative retryable polling failures.

The observer decorates the pinned SDK's existing backoff hooks and preserves its
delays, HTTP client, scheduler and update consumer. The SDK can reset backoff
twice during one successful cycle; timestamps are safe to refresh repeatedly,
and retries are counted only when the SDK requests a backoff delay. Invalid
responses cannot establish success. No token, user ID, chat ID, URL or message
content appears in meter labels.

Operators can distinguish a quiet healthy bot from a stalled poller using a
fresh success timestamp. Missing telemetry remains unknown; absence of error
logs alone does not establish recovery. Tests exercise successful empty polls
and failed requests through the real pinned SDK with mocked HTTP and scheduling.
