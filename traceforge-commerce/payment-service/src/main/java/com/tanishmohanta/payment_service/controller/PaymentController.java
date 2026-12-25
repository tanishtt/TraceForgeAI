package com.tanishmohanta.payment_service.controller;

import com.tanishmohanta.payment_service.entity.Payment;
import com.tanishmohanta.payment_service.service.PaymentService;
import org.springframework.web.bind.annotation.*;

@lombok.extern.slf4j.Slf4j
@RestController
public class PaymentController {
    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping("/checkout")
    public Payment record(@RequestBody Payment payment) {
        var result = service.record(payment);
        log.info("Payment confirmed orderId={}", result.orderId());
        return result;
    }

    @GetMapping("/payment/{orderId}")
    public Payment find(@PathVariable String orderId) {
        return service.find(orderId);
    }
}
