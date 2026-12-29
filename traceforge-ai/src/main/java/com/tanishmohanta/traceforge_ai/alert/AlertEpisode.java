package com.tanishmohanta.traceforge_ai.alert;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "alert_episodes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AlertEpisode {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    private long version;
    private String fingerprint;
    private String application;
    @Column(name = "rule_name")
    private String rule;
    private String severity;
    private Instant startsAt;
    private Instant resolvedAt;
    private Instant receivedAt;
    @Column(length = 4096)
    private String summary;

    AlertEpisode(AlertInbox.Alert alert) {
        fingerprint = alert.fingerprint();
        startsAt = alert.startsAt();
        update(alert);
    }

    boolean update(AlertInbox.Alert alert) {
        if (receivedAt != null && (resolvedAt != null || "firing".equals(alert.status()))) return false;
        application = alert.labels().get("application");
        rule = alert.labels().get("alertname");
        severity = alert.labels().get("severity");
        summary = alert.annotations() == null ? "" : alert.annotations().getOrDefault("summary", "");
        resolvedAt = "resolved".equals(alert.status()) ? alert.endsAt() : null;
        receivedAt = Instant.now();
        return true;
    }

    public AlertInbox.Event event() {
        return new AlertInbox.Event(fingerprint, application, rule, severity,
                resolvedAt == null ? "firing" : "resolved", startsAt, resolvedAt, receivedAt, summary);
    }
}
