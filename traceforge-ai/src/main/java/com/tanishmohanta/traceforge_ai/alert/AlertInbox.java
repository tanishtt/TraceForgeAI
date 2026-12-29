package com.tanishmohanta.traceforge_ai.alert;

import com.tanishmohanta.traceforge_ai.incident.IncidentService;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
public class AlertInbox {
    private static final Logger log = LoggerFactory.getLogger(AlertInbox.class);
    private final AlertEpisodeRepository episodes;

    private final IncidentService incidents;

    public AlertInbox(AlertEpisodeRepository episodes, IncidentService incidents) {
        this.incidents = incidents;
        this.episodes = episodes;
    }

    public record Alert(String fingerprint, String status, Instant startsAt, Instant endsAt,
                        Map<String, String> labels, Map<String, String> annotations) {
        public Alert {
            // Match PostgreSQL timestamp precision before looking up retry deliveries.
            if (startsAt != null) startsAt = startsAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            if (endsAt != null) endsAt = endsAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        }
    }
    public record Event(String fingerprint, String application, String rule, String severity,
                        String status, Instant startsAt, Instant resolvedAt, Instant receivedAt, String summary) {}

    @Transactional
    public void receive(List<Alert> alerts) {
        if (alerts == null || alerts.isEmpty() || alerts.size() > 100)
            throw new ResponseStatusException(BAD_REQUEST, "Expected 1 to 100 alerts");
        for (Alert a : alerts) {
            if (a == null || a.fingerprint() == null || a.fingerprint().isBlank() || a.startsAt() == null
                    || a.status() == null || !Set.of("firing", "resolved").contains(a.status())
                    || a.labels() == null || a.labels().get("application") == null || a.labels().get("application").isBlank()
                    || a.labels().get("alertname") == null || a.labels().get("alertname").isBlank()
                    || ("resolved".equals(a.status()) && (a.endsAt() == null || a.endsAt().isBefore(a.startsAt()))))
                throw new ResponseStatusException(BAD_REQUEST, "Invalid alert");
        }
        for (Alert a : alerts) {
            var existing = episodes.findByFingerprintAndStartsAt(a.fingerprint(), a.startsAt());
            AlertEpisode episode;
            if (existing.isPresent()) {
                episode = existing.get();
                if (!episode.update(a)) continue;
            } else {
                episode = episodes.save(new AlertEpisode(a));
            }
            incidents.record(episode);
            Event event = episode.event();
            log.info("Alert {} rule={} service={} fingerprint={} started={}", event.status(), event.rule(),
                    event.application(), event.fingerprint(), event.startsAt());
        }
    }

    @Transactional(readOnly = true)
    public List<Event> recent() {
        return episodes.findTop200ByOrderByReceivedAtDescIdDesc().stream().map(AlertEpisode::event).toList();
    }
}
