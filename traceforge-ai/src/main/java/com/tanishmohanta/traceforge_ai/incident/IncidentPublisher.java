package com.tanishmohanta.traceforge_ai.incident;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("incidents.kafka.bootstrap")
class IncidentMessaging {
    @Bean(destroyMethod = "close")
    Producer<String, String> incidentProducer(@Value("${incidents.kafka.bootstrap}") String bootstrap) {
        return new KafkaProducer<>(Map.of("bootstrap.servers", bootstrap, "acks", "all",
                "max.block.ms", 3000, "request.timeout.ms", 5000, "delivery.timeout.ms", 10000),
                new StringSerializer(), new StringSerializer());
    }
}

@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty("incidents.kafka.bootstrap")
public class IncidentPublisher {
    private final IncidentEventRepository events;
    private final Producer<String, String> producer;
    private final ObjectMapper json;

    record Notification(long eventId, UUID incidentId, IncidentEvent.Type type, Instant recordedAt) {}

    // Read committed events without holding a database transaction during broker I/O.
    @Scheduled(fixedDelay = 2000)
    public void publishPending() {
        for (IncidentEvent e : events.findTop30ByPublishedAtIsNullOrderById()) {
            try {
                var message = new Notification(e.getId(), e.getIncidentId(), e.getEventType(), e.getRecordedAt());
                producer.send(new ProducerRecord<>("tf.workflow.v1", e.getIncidentId().toString(),
                        json.writeValueAsString(message))).get(12, TimeUnit.SECONDS);
                events.markPublished(e.getId(), Instant.now());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                log.warn("Incident event {} pending retry ({})", e.getId(), ex.getClass().getSimpleName());
                return;
            }
        }
    }
}
