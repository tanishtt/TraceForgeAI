package com.tanishmohanta.payment_service.controller;

import com.tanishmohanta.payment_service.entity.Payment;
import com.tanishmohanta.payment_service.service.PaymentService;
import org.springframework.web.bind.annotation.*;

@RestController
public class PaymentController {
    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping("/checkout")
    public Payment record(@RequestBody Payment payment) {
        return service.record(payment);
    }

    @GetMapping("/payment/{orderId}")
    public Payment find(@PathVariable String orderId) {
        return service.find(orderId);
    }
}
