package com.tanishmohanta.traceforge_ai.evidence;

import com.tanishmohanta.traceforge_ai.incident.*;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class EvidenceService {
    private final IncidentService incidents;
    private final IncidentEventRepository events;
    private final EvidenceRepository evidence;
    private final TelemetryClient telemetry;
    private final ObjectMapper json;

    public record Snapshot(long eventId, Instant collectedAt, TelemetryClient.Report data, Set<UUID> relatedIncidents) {}

    // Re-read the authoritative event. A replay after a consumer crash needs no new telemetry queries.
    public void collect(long eventId, UUID incidentId) {
        if (evidence.existsById(eventId)) return;
        var event = events.findById(eventId).orElse(null);
        if (event == null || !event.getIncidentId().equals(incidentId)) return;
        var incident = incidents.details(incidentId).incident();
        var result = telemetry.capture(incident, event.getEventType(), event.getRecordedAt());
        evidence.save(new Evidence(eventId, incidentId, json.writeValueAsString(result),
                event.getEventType() == IncidentEvent.Type.INCIDENT_OPENED));
    }

    public List<Snapshot> read(UUID id) {
        var incident = incidents.details(id).incident(); // Unknown incident is 404, pending collection is an empty list.
        return evidence.findByIncidentIdOrderByEventId(id).stream()
                .map(row -> snapshot(row, incident))
                .toList();
    }

    private Snapshot snapshot(Evidence row, IncidentService.Summary incident) {
        var report = json.readValue(row.getSnapshot(), TelemetryClient.Report.class);
        var related = new LinkedHashSet<UUID>();
        if (report.event() == IncidentEvent.Type.INCIDENT_OPENED) {
            for (String peer : List.of("inventory-service", "payment-service")) {
                boolean caller = incident.rule().equals("CheckoutErrors") && incident.application().equals("order-service");
                boolean target = incident.rule().equals("ServiceUnavailable") && incident.application().equals(peer);
                if (!caller && !target) continue;
                var candidates = evidence.candidates(caller ? peer : "order-service",
                        caller ? "ServiceUnavailable" : "CheckoutErrors",
                        incident.startsAt().minusSeconds(90), incident.startsAt().plusSeconds(90));
                for (var candidate : candidates) {
                    var other = json.readValue(candidate.getSnapshot(), TelemetryClient.Report.class);
                    if (other.event() == IncidentEvent.Type.INCIDENT_OPENED
                            && (matches(report, other, peer) || matches(other, report, peer))) {
                        related.add(candidate.getIncidentId());
                    }
                }
            }
        }
        return new Snapshot(row.getEventId(), row.getCollectedAt(), report, related);
    }

    // Require a shared request AND a failed call to the exact affected dependency.
    private boolean matches(TelemetryClient.Report report, TelemetryClient.Report other, String peer) {
        return report.traces().stream().anyMatch(trace ->
                other.logs().stream().anyMatch(line -> line.traceId().equals(trace.traceId()))
                && trace.spans().stream().anyMatch(span -> span.error()
                    && span.service().equals("order-service") && peer.equals(span.peer())));
    }
}
