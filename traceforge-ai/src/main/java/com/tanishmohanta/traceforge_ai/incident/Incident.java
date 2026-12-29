package com.tanishmohanta.traceforge_ai.incident;

import com.tanishmohanta.traceforge_ai.alert.AlertEpisode;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity
@Table(name = "incidents")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Incident {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "episode_id")
    private AlertEpisode episode;
    private Instant openedAt;
    private String status;

    Incident(AlertEpisode episode) {
        this.episode = episode;
        openedAt = episode.event().receivedAt();
        status = "OPEN";
    }
}
