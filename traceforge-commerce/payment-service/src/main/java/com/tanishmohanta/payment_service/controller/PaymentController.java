package com.tanishmohanta.payment_service.controller;

import com.tanishmohanta.payment_service.dto.PaymentDto;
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
    public PaymentDto record(@RequestBody PaymentDto payment) {
        var result = service.record(payment);
        log.info("Payment confirmed orderId={}", result.orderId());
        return result;
    }

    @GetMapping("/payment/{orderId}")
    public PaymentDto find(@PathVariable String orderId) {
        return service.find(orderId);
    }
}
