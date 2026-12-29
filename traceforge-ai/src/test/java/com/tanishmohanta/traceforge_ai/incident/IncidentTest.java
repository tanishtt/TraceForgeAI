package com.tanishmohanta.traceforge_ai.incident;

import com.tanishmohanta.traceforge_ai.alert.AlertInbox;
import java.time.Instant;
import java.util.*;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class IncidentTest {
    @Autowired AlertInbox inbox;
    @Autowired IncidentService service;
    @Autowired IncidentEventRepository events;
    @Autowired ObjectMapper json;

    private AlertInbox.Alert alert(String status, int seconds) {
        Instant at = Instant.parse("2026-01-01T00:00:00.123456789Z").plusSeconds(seconds);
        return new AlertInbox.Alert("test", status, at, at.plusSeconds(10),
                Map.of("application", "order-service", "alertname", "CheckoutErrors", "severity", "critical"),
                Map.of("summary", "Checkout failed"));
    }

    @Test void repeatedAndStaleAlertsDoNotDuplicateOrResolveIncidents() {
        var firing = alert("firing", 0);
        inbox.receive(List.of(firing, firing));
        var open = service.list("order-service", "OPEN", "firing", 0, 20);
        assertEquals(1, open.size());
        var id = open.getFirst().id();
        assertEquals("critical", open.getFirst().severity());
        inbox.receive(List.of(alert("resolved", 0), firing, alert("resolved", 0)));
        var details = service.details(id);
        assertEquals("OPEN", details.incident().status());
        assertEquals("resolved", details.incident().alertStatus());
        assertEquals(List.of("INCIDENT_OPENED", "ALERT_CLEARED"),
                details.timeline().stream().map(e -> e.type().name()).toList());
        assertTrue(service.list(null, null, "firing", 0, 20).isEmpty());
        inbox.receive(List.of(alert("firing", 30)));
        assertEquals(2, service.list(null, null, null, 0, 20).size());
        assertNotEquals(id, service.list(null, null, "firing", 0, 1).getFirst().id());
        assertTrue(service.list("payment-service", null, null, 0, 1).isEmpty());
    }

    @Test void resolvedFirstAndInvalidBatchesDoNotOpenIncidents() {
        inbox.receive(List.of(alert("resolved", 0), alert("firing", 0)));
        assertTrue(service.list(null, null, null, 0, 20).isEmpty());
        assertThrows(ResponseStatusException.class, () -> inbox.receive(List.of(alert("firing", 50), alert("?", 60))));
        assertEquals(0, events.count());
    }

    @Test void unknownIncidentAndBadPaginationAreRejected() {
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.details(UUID.randomUUID()))
                .getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.list(null, null, null, 0, 201))
                .getStatusCode().value());
    }

    @Test void failedDeliveryRetriesInOrderAndAcknowledgedEventsStayInTimeline() {
        inbox.receive(List.of(alert("firing", 0), alert("resolved", 0)));
        var kafka = new MockProducer<String, String>(true, null, new StringSerializer(), new StringSerializer());
        var publisher = new IncidentPublisher(events, kafka, json);
        kafka.sendException = new IllegalStateException("Unavailable");
        publisher.publishPending();
        assertEquals(2, events.findTop30ByPublishedAtIsNullOrderById().size());
        kafka.sendException = null;
        publisher.publishPending();
        publisher.publishPending();
        assertEquals(2, kafka.history().size());
        assertTrue(kafka.history().getFirst().value().contains("INCIDENT_OPENED"));
        assertTrue(kafka.history().getLast().value().contains("ALERT_CLEARED"));
        assertEquals(kafka.history().getFirst().key(), kafka.history().getLast().key());
        assertTrue(events.findTop30ByPublishedAtIsNullOrderById().isEmpty());
        assertEquals(2, events.count());
    }
}
