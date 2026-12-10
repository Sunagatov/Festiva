package com.festiva.metrics;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.telegram.telegrambots.longpolling.BotSession;
import org.telegram.telegrambots.longpolling.interfaces.BackOff;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.longpolling.util.DefaultGetUpdatesGenerator;
import org.telegram.telegrambots.meta.TelegramUrl;

import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TelegramPollingMetricsTest {
    @Test
    void retryPreservesDelayAndDoesNotInventSuccess() {
        var clock = new MockClock();
        var registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
        var metrics = new TelegramPollingMetrics(registry);
        var delegate = mock(BackOff.class);
        when(delegate.nextBackOffMillis()).thenReturn(1700L);
        var observed = metrics.observe(delegate);

        clock.add(Duration.ofSeconds(10));
        assertThat(observed.nextBackOffMillis()).isEqualTo(1700L);
        assertThat(registry.get("festiva.telegram.poll.last.completed.seconds").gauge().value()).isEqualTo(10);
        assertThat(registry.get("festiva.telegram.poll.last.success.seconds").gauge().value()).isZero();
        assertThat(registry.get("festiva.telegram.poll.failures").counter().count()).isEqualTo(1);

        clock.add(Duration.ofSeconds(5));
        observed.reset();
        observed.reset();
        verify(delegate, times(2)).reset();
        assertThat(registry.get("festiva.telegram.poll.last.success.seconds").gauge().value()).isEqualTo(15);
        assertThat(registry.get("festiva.telegram.poll.failures").counter().count()).isEqualTo(1);
        clock.add(Duration.ofSeconds(5));
        observed.nextBackOffMillis();
        assertThat(registry.get("festiva.telegram.poll.last.success.seconds").gauge().value()).isEqualTo(15);
    }

    @Test
    void realSdkEmptyPollRefreshesHeartbeatWithoutDeliveringAnUpdate() throws Exception {
        var clock = new MockClock();
        var registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
        var metrics = new TelegramPollingMetrics(registry);
        var client = mock(OkHttpClient.class);
        var executor = mock(ScheduledExecutorService.class);
        doReturn(mock(ScheduledFuture.class)).when(executor)
                .scheduleAtFixedRate(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        var failedPoll = new AtomicBoolean();
        var pollBody = new AtomicReference<>("{\"ok\":true,\"result\":[]}");
        when(client.newCall(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            boolean webhook = request.url().encodedPath().toLowerCase(java.util.Locale.ROOT).endsWith("/deletewebhook");
            int status = !webhook && failedPoll.get() ? 500 : 200;
            String body = webhook ? "{\"ok\":true,\"result\":true}" : pollBody.get();
            var call = mock(Call.class);
            when(call.execute()).thenReturn(new Response.Builder().request(request)
                    .protocol(Protocol.HTTP_1_1).code(status).message("test")
                    .body(ResponseBody.create(body, MediaType.get("application/json"))).build());
            return call;
        });
        var consumer = mock(LongPollingUpdateConsumer.class);
        var delegate = mock(BackOff.class); // zero backoff avoids sleeping in this SDK fixture
        var session = new BotSession(new ObjectMapper(), client, executor, "fixture-token",
                () -> TelegramUrl.DEFAULT_URL, new DefaultGetUpdatesGenerator(),
                () -> metrics.observe(delegate), consumer);
        try {
            session.start();
            var task = ArgumentCaptor.forClass(Runnable.class);
            verify(executor).scheduleAtFixedRate(task.capture(), anyLong(), anyLong(), any(TimeUnit.class));
            clock.add(Duration.ofSeconds(10));
            task.getValue().run();
            assertThat(registry.get("festiva.telegram.poll.last.success.seconds").gauge().value()).isEqualTo(10);
            verifyNoInteractions(consumer); // an idle bot is still positively polling

            failedPoll.set(true);
            clock.add(Duration.ofSeconds(10));
            task.getValue().run();
            assertThat(registry.get("festiva.telegram.poll.last.completed.seconds").gauge().value()).isEqualTo(20);
            assertThat(registry.get("festiva.telegram.poll.last.success.seconds").gauge().value()).isEqualTo(10);
            assertThat(registry.get("festiva.telegram.poll.failures").counter().count()).isEqualTo(1);
            failedPoll.set(false);
            pollBody.set("not JSON");
            clock.add(Duration.ofSeconds(10));
            task.getValue().run();
            assertThat(registry.get("festiva.telegram.poll.last.success.seconds").gauge().value()).isEqualTo(10);
            verifyNoInteractions(consumer);
            assertThat(registry.getMeters()).allSatisfy(meter -> assertThat(meter.getId().getTags()).isEmpty());
        } finally {
            session.close();
            registry.close();
        }
    }
}
