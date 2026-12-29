package com.tanishmohanta.traceforge_ai.evidence;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class EvidenceController {
    private final EvidenceService evidence;

    @GetMapping("/api/v1/incidents/{id}/evidence")
    public List<EvidenceService.Snapshot> read(@PathVariable UUID id) {
        return evidence.read(id);
    }
}
