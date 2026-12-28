package com.tanishmohanta.traceforge_ai.alert;

import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class AlertInboxTest {
    @Autowired AlertInbox inbox;
    private final Instant start = Instant.parse("2026-01-01T00:00:00Z");

    private AlertInbox.Alert alert(String status, Instant at) {
        return new AlertInbox.Alert("abc", status, at, at.plusSeconds(60),
                Map.of("application", "order-service", "alertname", "CheckoutErrors"), Map.of());
    }

    @Test void repeatedAndDelayedDeliveriesCannotReopenAnEpisode() {
        var firing = alert("firing", start);
        inbox.receive(List.of(firing, firing));
        assertEquals(1, inbox.recent().size());
        inbox.receive(List.of(alert("resolved", start)));
        inbox.receive(List.of(firing));
        assertEquals("resolved", inbox.recent().getFirst().status());
        inbox.receive(List.of(alert("firing", start.plusSeconds(100))));
        assertEquals(2, inbox.recent().size());
        assertNull(inbox.recent().getFirst().resolvedAt());
    }

    @Test void invalidBatchDoesNotLeavePartialResults() {
        assertThrows(ResponseStatusException.class, () ->
                inbox.receive(List.of(alert("firing", start), alert("bad", start))));
        assertTrue(inbox.recent().isEmpty());
    }

    @Test void webhookFailsClosed() {
        var body = new AlertController.Notification(List.of(alert("firing", start)));
        assertThrows(ResponseStatusException.class, () -> new AlertController(inbox, "").receive("", body));
        var api = new AlertController(inbox, "test");
        assertThrows(ResponseStatusException.class, () -> api.receive("Bearer wrong", body));
        api.receive("Bearer test", body);
        assertEquals(1, api.alerts().size());
    }
}
