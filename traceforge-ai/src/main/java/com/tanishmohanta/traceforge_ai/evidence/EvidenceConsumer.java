package com.tanishmohanta.traceforge_ai.evidence;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.*;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@ConditionalOnProperty("incidents.kafka.bootstrap")
public class EvidenceConsumer {
    private final EvidenceService service;
    private final ObjectMapper json;
    private final String bootstrap;
    private KafkaConsumer<String, String> consumer;

    EvidenceConsumer(EvidenceService service, ObjectMapper json,
                     @Value("${incidents.kafka.bootstrap}") String bootstrap) {
        this.service = service;
        this.json = json;
        this.bootstrap = bootstrap;
    }

    // One event per poll so committing never skips unprocessed records.
    @Scheduled(fixedDelay = 1000)
    public synchronized void poll() {
        try {
            if (consumer == null) {
                consumer = new KafkaConsumer<>(Map.of("bootstrap.servers", bootstrap,
                        "group.id", "traceforge-evidence-v1", "auto.offset.reset", "earliest",
                        "enable.auto.commit", false, "max.poll.records", 1),
                        new StringDeserializer(), new StringDeserializer());
                consumer.subscribe(List.of("tf.workflow.v1"));
            }
            for (var record : consumer.poll(Duration.ofMillis(500))) {
                // Give the Java agent and Collector time to flush spans. Leave this offset uncommitted.
                long age = System.currentTimeMillis() - record.timestamp();
                if (age >= 0 && age < 8000) {
                    consumer.seek(new org.apache.kafka.common.TopicPartition(record.topic(), record.partition()),
                            record.offset());
                    return;
                }
                accept(record.value());
                consumer.commitSync(Duration.ofSeconds(5));
            }
        } catch (RuntimeException ex) {
            log.warn("Evidence collection will resume from committed offset", ex);
            close();
        }
    }

    void accept(String value) {
        long eventId;
        UUID incidentId;
        try {
            var message = json.readTree(value);
            eventId = message.path("eventId").asLong(0);
            incidentId = UUID.fromString(message.path("incidentId").asString(""));
            if (eventId <= 0) throw new IllegalArgumentException();
        } catch (RuntimeException invalid) {
            log.warn("Skipping invalid workflow notification");
            return;
        }
        service.collect(eventId, incidentId);
    }

    @PreDestroy
    synchronized void close() {
        if (consumer != null) consumer.close(Duration.ofSeconds(2));
        consumer = null;
    }
}
