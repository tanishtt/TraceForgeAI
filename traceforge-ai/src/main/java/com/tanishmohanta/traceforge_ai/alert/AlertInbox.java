package com.tanishmohanta.traceforge_ai.alert;

import java.time.Instant;
import java.util.LinkedHashMap;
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
    private final Map<Episode, Event> latest = new LinkedHashMap<>();
    private static final int CAPACITY = 200;

    public record Alert(String fingerprint, String status, Instant startsAt, Instant endsAt,
                        Map<String, String> labels, Map<String, String> annotations) {}
    public record Event(String fingerprint, String application, String rule, String severity,
                        String status, Instant startsAt, Instant resolvedAt, Instant receivedAt, String summary) {}
    private record Episode(String fingerprint, Instant startsAt) {}

    public synchronized void receive(List<Alert> alerts) {
        if (alerts == null || alerts.isEmpty() || alerts.size() > 100)
            throw new ResponseStatusException(BAD_REQUEST, "Expected 1 to 100 alerts");
        for (Alert a : alerts) {
            if (a == null || a.fingerprint() == null || a.fingerprint().isBlank() || a.startsAt() == null
                    || a.status() == null || !Set.of("firing", "resolved").contains(a.status())
                    || a.labels() == null || a.labels().get("application") == null
                    || a.labels().get("alertname") == null
                    || ("resolved".equals(a.status()) && (a.endsAt() == null || a.endsAt().isBefore(a.startsAt()))))
                throw new ResponseStatusException(BAD_REQUEST, "Invalid alert");
        }
        for (Alert a : alerts) {
            Episode key = new Episode(a.fingerprint(), a.startsAt());
            Event prior = latest.get(key);
            if (prior != null && (prior.status().equals(a.status()) || prior.status().equals("resolved"))) continue;
            Event event = new Event(a.fingerprint(), a.labels().get("application"), a.labels().get("alertname"),
                    a.labels().get("severity"), a.status(), a.startsAt(),
                    "resolved".equals(a.status()) ? a.endsAt() : null, Instant.now(),
                    a.annotations() == null ? "" : a.annotations().getOrDefault("summary", ""));
            latest.remove(key);
            latest.put(key, event);
            if (latest.size() > CAPACITY) latest.remove(latest.keySet().iterator().next());
            log.info("Alert {} rule={} service={} fingerprint={} started={}", event.status(), event.rule(),
                    event.application(), event.fingerprint(), event.startsAt());
        }
    }

    public synchronized List<Event> recent() {
        return List.copyOf(latest.values()).reversed();
    }
}
