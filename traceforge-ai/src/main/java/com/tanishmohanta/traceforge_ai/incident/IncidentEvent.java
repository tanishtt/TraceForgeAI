package com.tanishmohanta.traceforge_ai.incident;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity
@Table(name = "incident_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID incidentId;
    @Enumerated(EnumType.STRING)
    private Type eventType;
    private Instant recordedAt;
    private Instant publishedAt;

    public enum Type { INCIDENT_OPENED, ALERT_CLEARED }

    IncidentEvent(Incident incident, Type type) {
        incidentId = incident.getId();
        eventType = type;
        recordedAt = incident.getEpisode().event().receivedAt();
    }
}
