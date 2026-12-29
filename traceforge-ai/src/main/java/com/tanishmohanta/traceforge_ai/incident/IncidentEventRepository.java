package com.tanishmohanta.traceforge_ai.incident;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;

public interface IncidentEventRepository extends JpaRepository<IncidentEvent, Long> {
    List<IncidentEvent> findByIncidentIdOrderById(UUID incidentId);
    List<IncidentEvent> findTop30ByPublishedAtIsNullOrderById();

    @Transactional
    @Modifying
    @Query("update IncidentEvent e set e.publishedAt = :at where e.id = :id and e.publishedAt is null")
    void markPublished(Long id, Instant at);
}
