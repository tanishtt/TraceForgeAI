package com.tanishmohanta.traceforge_ai.incident;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/incidents")
@RequiredArgsConstructor
public class IncidentController {
    private final IncidentService service;

    @GetMapping
    public List<IncidentService.Summary> list(@RequestParam(required = false) String application,
            @RequestParam(required = false) String status, @RequestParam(required = false) String alertStatus,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return service.list(application, status, alertStatus, page, size);
    }

    @GetMapping("/{id}")
    public IncidentService.Details get(@PathVariable UUID id) {
        return service.details(id);
    }
}
