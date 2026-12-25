package com.tanishmohanta.order_service.client;

import com.tanishmohanta.order_service.dto.CheckoutRequest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class CheckoutClient {
    private final RestClient http;
    private final String inventory;
    private final String payment;

    public CheckoutClient(@Value("${commerce.inventory}") String inventory,
                          @Value("${commerce.payment}") String payment) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        this.http = RestClient.builder().requestFactory(factory).build();
        this.inventory = inventory;
        this.payment = payment;
    }

    record Reservation(String orderId, String sku, int quantity, long priceCents) {}

    public long reserve(String id, CheckoutRequest request) {
        var result = http.post().uri(inventory + "/checkout")
                .body(Map.of("orderId", id, "sku", request.sku(), "quantity", request.quantity()))
                .retrieve().body(Reservation.class);
        if (result == null || !id.equals(result.orderId()) || !request.sku().equals(result.sku())
                || result.quantity() != request.quantity() || result.priceCents() <= 0)
            throw new IllegalStateException("Invalid reservation response");
        return result.priceCents();
    }

    public void pay(String id, long amount) {
        http.post().uri(payment + "/checkout").body(Map.of("orderId", id, "amountCents", amount))
                .retrieve().toBodilessEntity();
    }
}
