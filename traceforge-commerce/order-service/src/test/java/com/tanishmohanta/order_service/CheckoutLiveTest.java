package com.tanishmohanta.order_service;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "commerce.live", matches = "true")
class CheckoutLiveTest {
    private final RestClient http = RestClient.create();
    private final String sku = "book-" + UUID.randomUUID();
    private final String order = "http://127.0.0.1:8281";
    private final String payment = "http://127.0.0.1:8282";
    private final String inventory = "http://127.0.0.1:8283";

    record Stock(String sku, int quantity, long priceCents) {}
    record Cart(String sku, int quantity) {}
    record Receipt(String orderId, long amountCents) {}
    record Purchase(String id, String sku, int quantity, long amountCents, String status) {}

    private Purchase checkout(String key, int quantity) {
        return http.post().uri(order + "/checkout").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).body(new Cart(sku, quantity))
                .retrieve().body(Purchase.class);
    }

    private int buyLastUnit() {
        try {
            assertEquals("COMPLETED", checkout(UUID.randomUUID().toString(), 1).status());
            return 200;
        } catch (RestClientResponseException ex) {
            return ex.getStatusCode().value();
        }
    }

    private int balance() {
        return http.get().uri(inventory + "/inventory/" + sku).retrieve().body(Stock.class).quantity();
    }

    @Test
    void verifiesCheckoutAndStockContention() {
        http.put().uri(inventory + "/inventory").body(new Stock(sku, 3, 350)).retrieve().toBodilessEntity();
        String key = UUID.randomUUID().toString();
        Purchase purchase = checkout(key, 2);
        assertEquals("COMPLETED", purchase.status());
        assertEquals(700, purchase.amountCents());
        assertEquals(purchase, checkout(key, 2));
        assertEquals(purchase, http.get().uri(order + "/order/" + purchase.id()).retrieve().body(Purchase.class));
        assertEquals(new Receipt(purchase.id(), 700),
                http.get().uri(payment + "/payment/" + purchase.id()).retrieve().body(Receipt.class));
        assertEquals(409, assertThrows(RestClientResponseException.class,
                () -> checkout(key, 1)).getStatusCode().value());
        assertEquals(400, assertThrows(RestClientResponseException.class,
                () -> checkout(UUID.randomUUID().toString(), 0)).getStatusCode().value());
        assertEquals(1, balance());

        var a = CompletableFuture.supplyAsync(this::buyLastUnit);
        var b = CompletableFuture.supplyAsync(this::buyLastUnit);
        assertEquals(java.util.Set.of(200, 409), java.util.Set.of(a.join(), b.join()));
        assertEquals(0, balance());
    }
}
