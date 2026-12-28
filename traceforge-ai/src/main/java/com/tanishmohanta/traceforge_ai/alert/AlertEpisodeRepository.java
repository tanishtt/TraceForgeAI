package com.tanishmohanta.traceforge_ai.alert;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertEpisodeRepository extends JpaRepository<AlertEpisode, Long> {
    Optional<AlertEpisode> findByFingerprintAndStartsAt(String fingerprint, Instant startsAt);
    List<AlertEpisode> findTop200ByOrderByReceivedAtDescIdDesc();
}
