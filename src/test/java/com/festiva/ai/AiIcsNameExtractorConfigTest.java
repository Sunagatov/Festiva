package com.festiva.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiIcsNameExtractorConfigTest {
    @ParameterizedTest
    @ValueSource(strings = {"gpt-6-luna", "gpt-4o-mini"})
    void sendsBoundedCompatibleRequestWithoutRetries(String modelName) throws Exception {
        var calls = new AtomicInteger();
        var request = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"error\":{\"message\":\"synthetic failure\",\"type\":\"server_error\"}}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(500, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var model = new AiIcsNameExtractorConfig().openAiChatModel(
                    "local-test-only", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1", modelName);
            assertThatThrownBy(() -> model.chat("Birthday of John")).isInstanceOf(RuntimeException.class);
            assertThat(calls.get()).isEqualTo(1);
            var payload = new ObjectMapper().readTree(request.get());
            assertThat(payload.get("max_completion_tokens").asInt()).isEqualTo(64);
            assertThat(payload.has("max_tokens")).isFalse();
            if (modelName.startsWith("gpt-6")) {
                assertThat(payload.get("reasoning_effort").asText()).isEqualTo("none");
                assertThat(payload.has("temperature")).isFalse();
            } else {
                assertThat(payload.get("temperature").asDouble()).isZero();
                assertThat(payload.has("reasoning_effort")).isFalse();
            }
        } finally {
            server.stop(0);
        }
    }
}
