package com.tanishmohanta.traceforge_ai.evidence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvidenceRepository extends JpaRepository<Evidence, Long> {
    @org.springframework.data.jpa.repository.Query("""
            select e from Evidence e join Incident i on i.id = e.incidentId
            where i.episode.application = :app and i.episode.rule = :rule
              and i.episode.startsAt between :start and :end
            """)
    List<Evidence> candidates(String app, String rule, java.time.Instant start, java.time.Instant end);

    java.util.Optional<Evidence> findFirstByAnalysisStatusOrderByEventId(String status);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query("""
            update Evidence e set e.analysisStatus = :status, e.analysisJson = :report
            where e.eventId = :id and e.analysisStatus = :expected
            """)
    int transition(long id, String expected, String status, String report);

    List<Evidence> findByIncidentIdOrderByEventId(UUID incidentId);
}
