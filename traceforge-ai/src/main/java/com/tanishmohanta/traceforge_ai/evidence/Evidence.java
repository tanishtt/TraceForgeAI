package com.tanishmohanta.traceforge_ai.evidence;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity
@Table(name = "incident_evidence")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Evidence {
    @Id
    private Long eventId;
    private UUID incidentId;
    private Instant collectedAt;
    @Column(columnDefinition = "text")
    private String snapshot;

    Evidence(long eventId, UUID incidentId, String snapshot) {
        this.eventId = eventId;
        this.incidentId = incidentId;
        this.snapshot = snapshot;
        collectedAt = Instant.now();
    }
}
