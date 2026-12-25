package com.tanishmohanta.order_service.controller;

import com.tanishmohanta.order_service.dto.CheckoutRequest;
import com.tanishmohanta.order_service.entity.Order;
import com.tanishmohanta.order_service.service.OrderService;
import org.springframework.web.bind.annotation.*;

@RestController
public class OrderController {
    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping("/checkout")
    public Order checkout(@RequestHeader("Idempotency-Key") String key, @RequestBody CheckoutRequest request) {
        return service.checkout(key, request);
    }

    @GetMapping("/order/{id}")
    public Order find(@PathVariable String id) {
        return service.find(id);
    }
}
