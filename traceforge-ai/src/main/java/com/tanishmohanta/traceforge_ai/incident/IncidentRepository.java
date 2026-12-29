package com.tanishmohanta.traceforge_ai.incident;

import com.tanishmohanta.traceforge_ai.alert.AlertEpisode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {
    Optional<Incident> findByEpisode(AlertEpisode episode);

    @Query("""
            select i from Incident i join fetch i.episode e
            where (:application is null or e.application = :application)
              and (:status is null or i.status = :status)
              and (:signal is null or (:signal = 'firing' and e.resolvedAt is null)
                   or (:signal = 'resolved' and e.resolvedAt is not null))
            order by i.openedAt desc, i.id desc
            """)
    List<Incident> search(String application, String status, String signal, Pageable page);
}
