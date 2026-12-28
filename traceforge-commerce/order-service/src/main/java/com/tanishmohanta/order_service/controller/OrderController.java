package com.tanishmohanta.order_service.controller;

import com.tanishmohanta.order_service.dto.CheckoutRequest;
import com.tanishmohanta.order_service.dto.OrderDto;
import com.tanishmohanta.order_service.service.OrderService;
import org.springframework.web.bind.annotation.*;

@RestController
public class OrderController {
    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping("/checkout")
    public OrderDto checkout(@RequestHeader("Idempotency-Key") String key, @RequestBody CheckoutRequest request) {
        return service.checkout(key, request);
    }

    @GetMapping("/order/{id}")
    public OrderDto find(@PathVariable String id) {
        return service.find(id);
    }
}
