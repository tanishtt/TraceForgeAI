package com.tanishmohanta.traceforge_ai.analysis;

import com.tanishmohanta.traceforge_ai.evidence.*;
import com.tanishmohanta.traceforge_ai.incident.IncidentService;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class AnalysisService {
    private final EvidenceRepository rows;
    private final EvidenceService evidence;
    private final IncidentService incidents;
    private final OpenAiClient client;
    private final ObjectMapper json;

    public record Report(Instant analyzedAt, Map<String, String> facts, OpenAiClient.Result result) {}
    public record View(UUID incidentId, Long eventId, String status, Report report) {}

    public View read(UUID id) {
        incidents.details(id);
        var snapshots = rows.findByIncidentIdOrderByEventId(id);
        for (var row : snapshots) {
            String status = row.getAnalysisStatus();
            if (status == null) continue;
            if (status.equals("PENDING") && !client.enabled()) status = "WAITING_FOR_KEY";
            return new View(id, row.getEventId(), status, row.getAnalysisJson() == null ? null :
                    json.readValue(row.getAnalysisJson(), Report.class));
        }
        return new View(id, null, snapshots.isEmpty() ? "AWAITING_EVIDENCE" : "NOT_QUEUED", null);
    }

    @Scheduled(fixedDelay = 3000)
    void processNext() {
        if (!client.enabled()) return;
        rows.findFirstByAnalysisStatusOrderByEventId("PENDING").ifPresent(this::process);
    }

    // Claim before the paid request. No Kafka offset or database transaction waits on OpenAI.
    private void process(Evidence row) {
        long event = row.getEventId();
        if (rows.transition(event, "PENDING", "RUNNING", null) != 1) return;
        String status;
        String report = null;
        try {
            var incident = incidents.details(row.getIncidentId()).incident();
            var snapshot = evidence.read(row.getIncidentId()).stream()
                    .filter(s -> s.eventId() == event).findFirst().orElseThrow();
            var facts = facts(incident.application(), incident.rule(), snapshot);
            if (facts.isEmpty()) {
                status = "INSUFFICIENT_EVIDENCE";
            } else {
                var result = client.analyze(facts);
                report = json.writeValueAsString(new Report(Instant.now(), facts, result));
                status = "COMPLETED";
            }
        } catch (RestClientResponseException ex) {
            status = "FAILED_HTTP_" + ex.getStatusCode().value();
        } catch (RuntimeException ex) {
            // Provider messages may contain sensitive request data.
            status = "FAILED";
        }
        rows.transition(event, "RUNNING", status, report);
    }

    private static final Set<String> APPS = Set.of("order-service", "inventory-service", "payment-service");
    private static final Map<String, String> SIGNALS = Map.of(
            "ServiceUnavailable", "scrape", "CheckoutErrors", "checkout5xxFraction",
            "CheckoutLatency", "checkoutP99Seconds", "DatabasePoolWaiting", "pendingConnections",
            "HighHeapUsage", "heapFraction");

    // Only known labels and measurements leave the cluster. Never forward free text or IDs.
    static Map<String, String> facts(String app, String rule, EvidenceService.Snapshot snapshot) {
        if (!APPS.contains(app) || !SIGNALS.containsKey(rule)) return Map.of();
        var data = snapshot.data();
        var facts = new LinkedHashMap<String, String>();
        data.metrics().forEach((name, value) -> {
            if (Set.of("up", "minimumUp", "ruleValue").contains(name) && Double.isFinite(value))
                facts.put(name.equals("ruleValue") ? SIGNALS.get(rule) : name, value.toString());
        });
        var errors = new LinkedHashSet<String>();
        for (var trace : data.traces()) {
            for (var span : trace.spans()) {
                if (!span.error() || !APPS.contains(span.service())) continue;
                boolean hasCode = span.httpStatus().matches("[45][0-9]{2}");
                if (APPS.contains(span.peer())) {
                    errors.add(span.service() + " call to " + span.peer() + " failed"
                            + (hasCode ? " with HTTP " + span.httpStatus() : " with no HTTP status recorded"));
                } else if (hasCode) {
                    errors.add(span.service() + " returned HTTP " + span.httpStatus() + " to the checkout client");
                }
            }
        }
        if (!errors.isEmpty()) facts.put("failedSpans", String.join(", ", errors));
        if (!data.logs().isEmpty()) facts.put("sampledReviewLogs", Integer.toString(data.logs().size()));
        for (var log : data.logs()) {
            if (Set.of("org.springframework.web.client.ResourceAccessException",
                    "java.net.ConnectException", "java.net.SocketTimeoutException").contains(log.exception()))
                facts.put("exception", log.exception());
        }
        if (facts.isEmpty()) return Map.of();
        facts.put("alert", app + " " + rule);
        facts.put("sources", data.sources().toString());
        if (!snapshot.relatedIncidents().isEmpty())
            facts.put("correlation", "CheckoutErrors and ServiceUnavailable share a failed dependency trace");
        return facts;
    }
}
