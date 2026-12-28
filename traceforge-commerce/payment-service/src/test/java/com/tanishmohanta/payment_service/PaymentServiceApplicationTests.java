package com.tanishmohanta.payment_service;

import com.tanishmohanta.payment_service.entity.Payment;
import com.tanishmohanta.payment_service.repository.PaymentRepository;
import com.tanishmohanta.payment_service.service.PaymentService;
import java.util.Optional;
import com.tanishmohanta.payment_service.dto.PaymentDto;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentServiceApplicationTests {
    private final PaymentRepository db = mock(PaymentRepository.class);
    private final PaymentService service = new PaymentService(db);

    @Test void nonPositiveAmountIsRejectedBeforeWriting() {
        var error = assertThrows(ResponseStatusException.class, () -> service.record(new PaymentDto("id",0)));
        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(db);
    }

    @Test void conflictingPaymentIsRejected() {
        when(db.findById("id")).thenReturn(Optional.of(new Payment("id",50)));
        var error = assertThrows(ResponseStatusException.class, () -> service.record(new PaymentDto("id",60)));
        assertEquals(409, error.getStatusCode().value());
    }
}
