package com.tanishmohanta.order_service;

import com.tanishmohanta.order_service.client.CheckoutClient;
import com.tanishmohanta.order_service.dto.CheckoutRequest;
import com.tanishmohanta.order_service.entity.Order;
import com.tanishmohanta.order_service.repository.OrderRepository;
import com.tanishmohanta.order_service.service.OrderService;
import java.util.Optional;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderServiceApplicationTests {
    private final OrderRepository db = mock(OrderRepository.class);
    private final CheckoutClient client = mock(CheckoutClient.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final OrderService service = new OrderService(db, client, meters);
    private final CheckoutRequest request = new CheckoutRequest("pen",2);

    @Test void timeoutAfterReservationRequiresReconciliation() {
        when(db.create(anyString(),eq("key"),eq(request))).thenReturn(true);
        when(client.reserve(anyString(),eq(request))).thenReturn(50L);
        doThrow(new ResourceAccessException("timeout")).when(client).pay(anyString(),eq(100L));
        when(db.find(anyString())).thenReturn(Optional.of(new Order("id","pen",2,100,"REVIEW")));
        var error = assertThrows(ResponseStatusException.class, () -> service.checkout("key",request));
        assertEquals(502, error.getStatusCode().value());
        verify(db).status(anyString(),eq("REVIEW"));
        assertEquals(1.0, meters.get("commerce.orders").tag("status", "REVIEW").counter().count());
    }

    @Test void duplicateCheckoutSkipsRemoteCalls() {
        var first = new Order("id","pen",2,100,"COMPLETED");
        when(db.byKey("key")).thenReturn(first);
        assertEquals(first,service.checkout("key",request));
        verifyNoInteractions(client);
        assertNull(meters.find("commerce.orders").counter());
    }
}
