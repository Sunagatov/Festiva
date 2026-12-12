package com.festiva.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.longpolling.interfaces.BackOff;

import java.util.concurrent.atomic.AtomicLong;

/** SDK polling outcomes, including successful empty polls; no Telegram payloads or identities. */
@Component
public class TelegramPollingMetrics {
    private final MeterRegistry registry;
    private final Counter failures;
    private final AtomicLong lastResult = new AtomicLong(-1);
    private final AtomicLong lastCompleted = new AtomicLong();
    private final AtomicLong lastSuccessful = new AtomicLong();

    public TelegramPollingMetrics(MeterRegistry registry) {
        this.registry = registry;
        failures = registry.counter("festiva.telegram.poll.failures");
        registry.gauge("festiva.telegram.poll.last.result", lastResult);
        registry.gauge("festiva.telegram.poll.last.completed.seconds", lastCompleted);
        registry.gauge("festiva.telegram.poll.last.success.seconds", lastSuccessful);
    }

    public BackOff observe(BackOff delegate) {
        return new BackOff() {
            @Override
            public void reset() {
                delegate.reset();
                // TelegramBots resets its backoff after a successfully decoded poll,
                // including empty results. Repeated resets only refresh timestamps.
                complete(true);
            }

            @Override
            public long nextBackOffMillis() {
                long delay = delegate.nextBackOffMillis();
                complete(false);
                return delay;
            }
        };
    }

    private void complete(boolean success) {
        try {
            long now = registry.config().clock().wallTime() / 1000;
            lastCompleted.set(now);
            lastResult.set(success ? 1 : 0);
            if (success) lastSuccessful.set(now);
            else failures.increment();
        } catch (RuntimeException ignored) {
            // Instrumentation must not change the SDK's polling or retry behaviour.
        }
    }
}
