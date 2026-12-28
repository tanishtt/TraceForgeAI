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

    record Reserve(String orderId, String sku, int quantity) {}
    record Reservation(String orderId, String sku, int quantity, long priceCents) {}

    private Reservation reserve(Reserve request) {
        return http.post().uri(inventory + "/checkout").body(request).retrieve().body(Reservation.class);
    }

    private Receipt pay(Receipt receipt) {
        return http.post().uri(payment + "/checkout").body(receipt).retrieve().body(Receipt.class);
    }

    @Test
    void simultaneousReservationRetriesDeductOnceAndKeepOriginalPrice() {
        http.put().uri(inventory + "/inventory").body(new Stock(sku, 5, 350)).retrieve().toBodilessEntity();
        var request = new Reserve(UUID.randomUUID().toString(), sku, 2);
        var first = CompletableFuture.supplyAsync(() -> reserve(request));
        var second = CompletableFuture.supplyAsync(() -> reserve(request));
        assertEquals(first.join(), second.join());
        assertEquals(3, balance());
        http.put().uri(inventory + "/inventory").body(new Stock(sku, 3, 499)).retrieve().toBodilessEntity();
        assertEquals(350, reserve(request).priceCents());
        var conflict = new Reserve(request.orderId(), sku, 1);
        assertEquals(409, assertThrows(RestClientResponseException.class,
                () -> reserve(conflict)).getStatusCode().value());
        assertEquals(3, balance());
    }

    @Test
    void simultaneousPaymentRetriesCannotOverwriteTheLedger() {
        var bill = new Receipt(UUID.randomUUID().toString(), 250);
        var first = CompletableFuture.supplyAsync(() -> pay(bill));
        var second = CompletableFuture.supplyAsync(() -> pay(bill));
        assertEquals(bill, first.join());
        assertEquals(bill, second.join());
        assertEquals(409, assertThrows(RestClientResponseException.class,
                () -> pay(new Receipt(bill.orderId(), 251))).getStatusCode().value());
        assertEquals(bill, http.get().uri(payment + "/payment/" + bill.orderId()).retrieve().body(Receipt.class));
    }

    @Test
    void parallelOrderRetriesShareOnePurchaseAndDoNotExposeTheRequestKey() {
        http.put().uri(inventory + "/inventory").body(new Stock(sku, 4, 300)).retrieve().toBodilessEntity();
        String key = UUID.randomUUID().toString();
        var first = CompletableFuture.supplyAsync(() -> attempt(key));
        var second = CompletableFuture.supplyAsync(() -> attempt(key));
        var a = first.join();
        var b = second.join();
        assertTrue(a != null || b != null);
        Purchase completed = checkout(key, 2);
        if (a != null) assertEquals(completed, a);
        if (b != null) assertEquals(completed, b);
        assertEquals(2, balance());
        String json = http.get().uri(order + "/order/" + completed.id()).retrieve().body(String.class);
        assertNotNull(json);
        assertFalse(json.contains("requestKey") || json.contains(key));
    }

    private Purchase attempt(String key) {
        try {
            return checkout(key, 2);
        } catch (RestClientResponseException ex) {
            // A duplicate can arrive while the winning order is still PENDING or RESERVED.
            assertEquals(409, ex.getStatusCode().value());
            return null;
        }
    }
}
