package com.tanishmohanta.traceforge_ai.evidence;

import com.tanishmohanta.traceforge_ai.alert.AlertInbox;
import com.tanishmohanta.traceforge_ai.incident.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class EvidenceTest {
    @Autowired AlertInbox inbox;
    @Autowired IncidentService incidents;
    @Autowired IncidentEventRepository events;
    @Autowired EvidenceRepository rows;
    @Autowired ObjectMapper json;

    private IncidentService.Details open(String app, String rule) {
        inbox.receive(List.of(new AlertInbox.Alert(app, "firing", Instant.now(), null,
                Map.of("application", app, "alertname", rule), Map.of())));
        return incidents.details(incidents.list(app, "OPEN", null, 0, 10).getFirst().id());
    }

    @Test void redeliveryIsSafeAndOnlyFailedPeerMatches() {
        var telemetry = mock(TelemetryClient.class);
        var service = new EvidenceService(incidents, events, rows, telemetry, json);
        var consumer = new EvidenceConsumer(service, json, "unused");
        var caller = open("order-service", "CheckoutErrors");
        var inventory = open("inventory-service", "ServiceUnavailable");
        var payment = open("payment-service", "ServiceUnavailable");
        var now = Instant.now();
        var log = new TelemetryClient.LogLine(now, "order-service", "review", "order", "abc", "");
        var failed = new TelemetryClient.Span("order-service", "POST", "inventory-service", "", true, 2);
        var trace = new TelemetryClient.Trace("abc", List.of(failed));
        var report = new TelemetryClient.Report(IncidentEvent.Type.INCIDENT_OPENED, now.minusSeconds(120),
                now, Map.of(), Map.of(), List.of(log), List.of(trace));
        when(telemetry.capture(any(), any(), any())).thenReturn(report);
        for (var detail : List.of(caller, inventory, payment)) {
            var message = json.writeValueAsString(Map.of("incidentId", detail.incident().id(),
                    "eventId", detail.timeline().getFirst().eventId()));
            consumer.accept(message);
            consumer.accept(message);
        }
        verify(telemetry, times(3)).capture(any(), any(), any());
        assertEquals(3, rows.count());
        assertEquals(Set.of(inventory.incident().id()),
                service.read(caller.incident().id()).getFirst().relatedIncidents());
        assertTrue(service.read(payment.incident().id()).getFirst().relatedIncidents().isEmpty());
    }

    @Test void missingSourcesAreExplicitAndClearingIsSeparate() {
        String offline = "http://127.0.0.1:1";
        var service = new EvidenceService(incidents, events, rows,
                new TelemetryClient(offline, offline, offline), json);
        var detail = open("inventory-service", "ServiceUnavailable");
        var id = detail.incident().id();
        var summary = detail.incident();
        inbox.receive(List.of(new AlertInbox.Alert(summary.fingerprint(), "resolved", summary.startsAt(),
                Instant.now(), Map.of("application", summary.application(), "alertname", summary.rule()), Map.of())));
        for (var event : incidents.details(id).timeline()) service.collect(event.eventId(), id);
        var snapshots = service.read(id);
        assertEquals(2, snapshots.size());
        assertEquals("unavailable", snapshots.getFirst().data().sources().get("prometheus"));
        assertEquals("ALERT_CLEARED", snapshots.getLast().data().event().name());
    }
}
