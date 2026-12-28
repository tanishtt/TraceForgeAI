package com.tanishmohanta.payment_service.service;

import com.tanishmohanta.payment_service.dto.PaymentDto;
import com.tanishmohanta.payment_service.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
public class PaymentService {
    private final PaymentRepository repository;

    public PaymentService(PaymentRepository repository) {
        this.repository = repository;
    }

    public PaymentDto find(String id) {
        return repository.findById(id).map(p -> new PaymentDto(p.getOrderId(), p.getAmountCents())).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Transactional
    public PaymentDto record(PaymentDto payment) {
        if (payment.orderId() == null || !payment.orderId().matches("[A-Za-z0-9_-]{1,80}") || payment.amountCents() <= 0)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid order ID or amount");
        repository.insertOnce(payment.orderId(), payment.amountCents());
        if (!payment.equals(find(payment.orderId())))
            throw new ResponseStatusException(CONFLICT, "Different payment already recorded for this order");
        return payment;
    }
}
