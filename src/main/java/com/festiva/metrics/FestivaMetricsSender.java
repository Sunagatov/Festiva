package com.festiva.metrics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "kafka", name = "enabled", havingValue = "true")
@SuppressWarnings("unused")
public class FestivaMetricsSender {

    private final KafkaProducer<String, String> producer;
    private final String topic;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @SuppressWarnings("unused")
    public FestivaMetricsSender(
            @Value("${kafka.bootstrap-servers}") String bootstrapServers,
            @Value("${kafka.api-key}") String apiKey,
            @Value("${kafka.api-secret}") String apiSecret,
            @Value("${kafka.topic}") String topic) {

        this.producer = new KafkaProducer<>(buildProperties(bootstrapServers, apiKey, apiSecret));
        this.topic = topic;
    }

    private static Properties buildProperties(String bootstrapServers, String apiKey, String apiSecret) {
        Properties props = new Properties();
        props.put("bootstrap.servers", bootstrapServers);
        props.put("security.protocol", "SASL_SSL");
        props.put("sasl.mechanism", "PLAIN");
        props.put("sasl.jaas.config",
                "org.apache.kafka.common.security.plain.PlainLoginModule required " +
                        "username=\"" + apiKey + "\" password=\"" + apiSecret + "\";");
        props.put("key.serializer", "org.apache.kafka.common.serialization.StringSerializer");
        props.put("value.serializer", "org.apache.kafka.common.serialization.StringSerializer");
        props.put("acks", "1");
        props.put("retries", 3);
        props.put("request.timeout.ms", 30000);
        props.put("delivery.timeout.ms", 60000);
        return props;
    }

    public void sendMetrics(Update update, String status, long processingTimeMillis) {
        try {
            String json = buildJson(update, status, processingTimeMillis);
            producer.send(new ProducerRecord<>(topic, json), (_, ex) -> {
                if (ex != null) {
                    log.atWarn()
                            .setMessage("metrics_kafka_send_failed")
                            .addKeyValue("topic", topic)
                            .addKeyValue("status", status)
                            .setCause(ex)
                            .log();
                }
            });
        } catch (RuntimeException e) {
            log.atWarn()
                    .setMessage("metrics_payload_build_failed")
                    .addKeyValue("topic", topic)
                    .addKeyValue("status", status)
                    .setCause(e)
                    .log();
        }
    }

    static String buildJson(Update update, String status, long processingTimeMillis) {
        String command = update.hasCallbackQuery() ? "callback" : update.hasMessage() ? "message" : "other";
        String outcome = "SUCCESS".equals(status) || "ERROR".equals(status) ? status : "OTHER";
        Map<String, Object> metrics = Map.of(
                "timestamp", Instant.now().toString(),
                "command", command,
                "status", outcome,
                "processingTimeMillis", Math.max(0, processingTimeMillis)
        );

        try {
            return OBJECT_MAPPER.writeValueAsString(metrics);
        } catch (JsonProcessingException e) {
            log.warn("metrics_serialize_failed");
            return "{}";
        }
    }

    @PreDestroy
    public void close() {
        producer.close(Duration.ofSeconds(10));
    }
}
