package com.tanishmohanta.traceforge_ai.analysis;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AnalysisController {
    private final AnalysisService analysis;

    @GetMapping("/api/v1/incidents/{id}/analysis")
    public AnalysisService.View read(@PathVariable UUID id) {
        return analysis.read(id);
    }
}
