package com.tanishmohanta.traceforge_ai.analysis;

import com.tanishmohanta.traceforge_ai.alert.AlertInbox;
import com.tanishmohanta.traceforge_ai.evidence.*;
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

@SpringBootTest(properties = {"evidence.prometheus=http://127.0.0.1:1", "evidence.loki=http://127.0.0.1:1"})
@Transactional
class AnalysisTest {
    @Autowired AlertInbox inbox;
    @Autowired IncidentService incidents;
    @Autowired EvidenceService offline;
    @Autowired EvidenceRepository rows;
    @Autowired ObjectMapper json;

    @Test void onlyAllowlistedFactsAndValidReferences() {
        var now = Instant.now();
        var data = new TelemetryClient.Report(IncidentEvent.Type.INCIDENT_OPENED, now, now, Map.of(),
                Map.of("ruleValue", 0.8), List.of(new TelemetryClient.LogLine(now, "order-service",
                "private text", "private order", "private trace", "private exception")),
                List.of(new TelemetryClient.Trace("private trace", List.of(new TelemetryClient.Span(
                        "order-service", "private operation", "inventory-service", "", true, 10),
                        new TelemetryClient.Span("order-service", "POST /checkout", "private host", "502", true, 10)))));
        var snapshot = new EvidenceService.Snapshot(1, now, data, Set.of(UUID.randomUUID()));
        var facts = AnalysisService.facts("order-service", "CheckoutErrors", snapshot);
        assertTrue(facts.containsKey("correlation"));
        assertTrue(facts.get("failedSpans").contains("inventory-service failed with no HTTP status recorded"));
        assertTrue(facts.get("failedSpans").contains("order-service returned HTTP 502"));
        var client = new OpenAiClient("private key", json);
        var request = json.valueToTree(client.request(facts));
        assertFalse(request.toString().contains("private"));
        assertTrue(request.at("/text/format/strict").asBoolean());
        assertFalse(request.path("store").asBoolean(true));
        var finding = new OpenAiClient.Finding("failed call", "medium", List.of("failedSpans"),
                "reason unknown", "inspect endpoints");
        var part = Map.of("type", "output_text", "text", json.writeValueAsString(finding));
        var response = json.valueToTree(Map.of("status", "completed", "output", List.of(
                Map.of("type", "reasoning"), Map.of("content", List.of(part)))));
        assertEquals(finding, client.parse(response, facts.keySet()).finding());
        assertThrows(IllegalStateException.class, () -> client.parse(response, Set.of("up")));
        assertThrows(IllegalStateException.class, () -> client.parse(json.readTree("{}"), facts.keySet()));
    }

    @Test void missingKeyAndMissingSourcesDoNotSpendTokens() {
        var now = Instant.now();
        String app = "inventory-service";
        inbox.receive(List.of(new AlertInbox.Alert("rca", "firing", now, null,
                Map.of("application", app, "alertname", "ServiceUnavailable"), Map.of())));
        var id = incidents.list(app, "OPEN", null, 0, 10).getFirst().id();
        long event = incidents.details(id).timeline().getFirst().eventId();
        var evidence = offline;
        evidence.collect(event, id);
        var client = mock(OpenAiClient.class);
        var worker = new AnalysisService(rows, evidence, incidents, client, json);
        worker.processNext();
        assertEquals("WAITING_FOR_KEY", worker.read(id).status());
        when(client.enabled()).thenReturn(true);
        worker.processNext();
        assertEquals("INSUFFICIENT_EVIDENCE", worker.read(id).status());
        verify(client, never()).analyze(any());
        assertEquals(0, rows.transition(event, "PENDING", "RUNNING", null));
    }

    @Test void paidRequestIsClaimedOnceAndReportIsReadable() {
        var now = Instant.now();
        var id = UUID.randomUUID();
        var row = mock(Evidence.class);
        when(row.getEventId()).thenReturn(7L);
        when(row.getIncidentId()).thenReturn(id);
        var repo = mock(EvidenceRepository.class);
        when(repo.findFirstByAnalysisStatusOrderByEventId("PENDING")).thenReturn(Optional.of(row));
        when(repo.transition(7, "PENDING", "RUNNING", null)).thenReturn(1, 0);
        var service = mock(IncidentService.class);
        var summary = new IncidentService.Summary(id, "OPEN", now, "inventory-service",
                "ServiceUnavailable", "critical", "", "", "firing", now, null);
        when(service.details(id)).thenReturn(new IncidentService.Details(summary, List.of()));
        var evidence = mock(EvidenceService.class);
        var data = new TelemetryClient.Report(IncidentEvent.Type.INCIDENT_OPENED, now, now,
                Map.of(), Map.of("up", 0.0), List.of(), List.of());
        when(evidence.read(id)).thenReturn(List.of(new EvidenceService.Snapshot(7, now, data, Set.of())));
        var client = mock(OpenAiClient.class);
        when(client.enabled()).thenReturn(true);
        var finding = new OpenAiClient.Finding("failed scrape", "low", List.of("up"), "unknown", "check pods");
        when(client.analyze(any())).thenReturn(new OpenAiClient.Result("test", finding, 100, 50));
        var worker = new AnalysisService(repo, evidence, service, client, json);
        worker.processNext();
        worker.processNext();
        verify(client, times(1)).analyze(any());
        var saved = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(repo).transition(eq(7L), eq("RUNNING"), eq("COMPLETED"), saved.capture());
        when(repo.findByIncidentIdOrderByEventId(id)).thenReturn(List.of(row));
        when(row.getAnalysisStatus()).thenReturn("COMPLETED");
        when(row.getAnalysisJson()).thenReturn(saved.getValue());
        assertEquals(finding, worker.read(id).report().result().finding());
    }
}
