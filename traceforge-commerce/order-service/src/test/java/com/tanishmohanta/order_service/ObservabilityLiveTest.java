package com.tanishmohanta.order_service;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "commerce.telemetry", matches = "true")
class ObservabilityLiveTest {
    private final RestClient http;
    private final Set<String> services = Set.of("order-service", "inventory-service", "payment-service");

    ObservabilityLiveTest() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(10));
        http = RestClient.builder().requestFactory(factory).build();
    }

    private JsonNode query(String url, String expression) {
        return http.get().uri(url + "?query={expr}", expression)
                .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
    }

    @Test
    void traceAndLogsFollowTheSameCheckout() throws InterruptedException {
        String trace = UUID.randomUUID().toString().replace("-", "");
        String sku = "probe-" + trace;
        http.put().uri("http://127.0.0.1:8283/inventory")
                .body(new CheckoutLiveTest.Stock(sku, 1, 350)).retrieve().toBodilessEntity();
        var order = http.post().uri("http://127.0.0.1:8281/checkout")
                .header("Idempotency-Key", trace)
                .header("traceparent", "00-" + trace + "-0123456789abcdef-01")
                .body(new CheckoutLiveTest.Cart(sku, 1)).retrieve().body(CheckoutLiveTest.Purchase.class);
        assertNotNull(order);
        assertEquals("COMPLETED", order.status());
        System.out.printf("Order %s   Trace %s%n", order.id(), trace);

        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        String missing = "";
        do {
            try {
                checkSignals(trace, order.id());
                return;
            } catch (RestClientException | AssertionError pending) {
                missing = pending.getMessage();
                Thread.sleep(3000);
            }
        } while (System.nanoTime() < deadline);
        fail("Telemetry incomplete for " + trace + " — " + missing);
    }

    private void checkSignals(String trace, String orderId) {
        String prom = "http://127.0.0.1:9390/api/v1/query";
        var counters = query(prom, "sum by (application) (http_server_requests_seconds_count{uri=\"/checkout\"}) > 0");
        var measured = new java.util.HashSet<String>();
        for (var row : counters.at("/data/result")) measured.add(row.at("/metric/application").asString());
        assertTrue(measured.containsAll(services), "Missing checkout metrics, saw " + measured);
        assertFalse(query(prom, "commerce_orders_total{status=\"COMPLETED\"} > 0").at("/data/result").isEmpty(),
                "Missing order counter");

        var logs = query("http://127.0.0.1:3310/loki/api/v1/query_range",
                "{service_name=~\"(order|inventory|payment)-service\"} |= \"" + orderId + "\" | trace_id=\"" + trace + "\"");
        var logged = new java.util.HashSet<String>();
        for (var stream : logs.at("/data/result")) logged.add(stream.at("/stream/service_name").asString());
        assertEquals(services, logged, "Loki service coverage");

        var spans = http.get().uri("http://127.0.0.1:3320/api/traces/" + trace)
                .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
        assertNotNull(spans);
        for (String service : services) assertTrue(spans.toString().contains("\"" + service + "\""),
                "Tempo trace missing " + service);
        var dashboard = http.get().uri("http://127.0.0.1:3300/api/dashboards/uid/commerce")
                .retrieve().body(JsonNode.class);
        assertNotNull(dashboard);
        assertTrue(dashboard.at("/dashboard/panels").size() >= 9, "Dashboard provisioning incomplete");
    }
}
