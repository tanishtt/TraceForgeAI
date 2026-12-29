package com.tanishmohanta.traceforge_ai.incident;

import com.tanishmohanta.traceforge_ai.alert.AlertEpisode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IncidentService {
    private final IncidentRepository incidents;
    private final IncidentEventRepository events;

    // The webhook transaction commits the alert, incident and pending notification together.
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AlertEpisode episode) {
        if (episode.event().resolvedAt() == null) {
            Incident incident = incidents.save(new Incident(episode));
            events.save(new IncidentEvent(incident, IncidentEvent.Type.INCIDENT_OPENED));
        } else {
            // A resolved-only delivery must not manufacture a new incident.
            incidents.findByEpisode(episode).ifPresent(incident ->
                    events.save(new IncidentEvent(incident, IncidentEvent.Type.ALERT_CLEARED)));
        }
    }

    public record Summary(UUID id, String status, Instant openedAt, String application, String rule,
                          String severity, String summary, String fingerprint, String alertStatus,
                          Instant startsAt, Instant resolvedAt) {}
    public record Entry(long eventId, IncidentEvent.Type type, Instant recordedAt) {}
    public record Details(Summary incident, List<Entry> timeline) {}

    public List<Summary> list(String application, String status, String signal, int page, int size) {
        if (page < 0 || size < 1 || size > 200 || (long) page * size > Integer.MAX_VALUE
                || (signal != null && !"firing".equals(signal) && !"resolved".equals(signal)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return incidents.search(application, status, signal, PageRequest.of(page, size))
                .stream().map(this::summary).toList();
    }

    public Details details(UUID id) {
        var incident = incidents.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var timeline = events.findByIncidentIdOrderById(id).stream()
                .map(e -> new Entry(e.getId(), e.getEventType(), e.getRecordedAt())).toList();
        return new Details(summary(incident), timeline);
    }

    private Summary summary(Incident incident) {
        var alert = incident.getEpisode().event();
        return new Summary(incident.getId(), incident.getStatus(), incident.getOpenedAt(),
                alert.application(), alert.rule(), alert.severity(), alert.summary(), alert.fingerprint(),
                alert.status(), alert.startsAt(), alert.resolvedAt());
    }
}
