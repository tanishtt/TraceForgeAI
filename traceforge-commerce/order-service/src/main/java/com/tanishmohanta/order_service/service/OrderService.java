package com.tanishmohanta.order_service.service;

import com.tanishmohanta.order_service.client.CheckoutClient;
import com.tanishmohanta.order_service.dto.CheckoutRequest;
import com.tanishmohanta.order_service.entity.Order;
import com.tanishmohanta.order_service.repository.OrderRepository;
import java.util.UUID;
import com.tanishmohanta.order_service.dto.OrderDto;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private final OrderRepository orders;
    private final CheckoutClient client;

    private final MeterRegistry meters;

    public OrderService(OrderRepository orders, CheckoutClient client, MeterRegistry meters) {
        this.meters = meters;
        this.orders = orders;
        this.client = client;
    }

    public OrderDto find(String id) {
        return orders.findById(id).map(this::response).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    // Each write commits independently. Never hold a database transaction across an HTTP call.
    public OrderDto checkout(String key, CheckoutRequest request) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,80}") || request.sku() == null
                || !request.sku().matches("[A-Za-z0-9_-]{1,80}") || request.quantity() <= 0)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid key, SKU or quantity");

        String id = UUID.randomUUID().toString();
        if (orders.create(id, key, request.sku(), request.quantity()) == 0) {
            OrderDto first = orders.findByRequestKey(key).map(this::response).orElseThrow();
            if (!first.sku().equals(request.sku()) || first.quantity() != request.quantity())
                throw new ResponseStatusException(CONFLICT, "Key already used for a different request");
            return outcome(first);
        }

        boolean reserved = false;
        try {
            long price = client.reserve(id, request);
            reserved = true;
            long amount = Math.multiplyExact(price, request.quantity());
            orders.reserve(id, amount);
            client.pay(id, amount);
            finish(id, "COMPLETED");
        } catch (RuntimeException failure) {
            if (!reserved && failure instanceof HttpClientErrorException.Conflict) {
                finish(id, "REJECTED"); //downstream service rejected the reservation or payment
            } else {
                log.error("Reconcile order {}", id, failure);
                finish(id, "REVIEW");
            }
        }
        return outcome(find(id));
    }

    private void finish(String id, String status) {
        orders.status(id, status);
        meters.counter("commerce.orders", "status", status).increment();
        log.info("Checkout finished orderId={} status={}", id, status);
    }

    private OrderDto response(Order row) {
        return new OrderDto(row.getId(), row.getSku(), row.getQuantity(), row.getAmountCents(), row.getStatus());
    }

    private OrderDto outcome(OrderDto order) {
        return switch (order.status()) {
            case "COMPLETED" -> order;
            case "REJECTED" -> throw new ResponseStatusException(CONFLICT, "Stock unavailable for " + order.id());
            case "REVIEW" -> throw new ResponseStatusException(BAD_GATEWAY, "Review order " + order.id());
            default -> throw new ResponseStatusException(CONFLICT, "Checkout in progress for " + order.id());
        };
    }
}
