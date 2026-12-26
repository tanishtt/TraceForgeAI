package com.tanishmohanta.traceforge_ai.alert;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class AlertController {
    private final AlertInbox inbox;
    private final String token;

    public AlertController(AlertInbox inbox, @Value("${alerts.token:}") String token) {
        this.inbox = inbox;
        this.token = token;
    }

    public record Notification(List<AlertInbox.Alert> alerts) {}

    @PostMapping("/webhooks/alertmanager")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void receive(@RequestHeader(value = "Authorization", defaultValue = "") String authorization,
                        @RequestBody Notification body) {
        if (token.isBlank() || !MessageDigest.isEqual(("Bearer " + token).getBytes(StandardCharsets.UTF_8),
                authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        inbox.receive(body.alerts());
    }

    @GetMapping("/alerts")
    public List<AlertInbox.Event> alerts() {
        return inbox.recent();
    }
}
