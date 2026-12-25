package com.tanishmohanta.inventory_service;

import com.tanishmohanta.inventory_service.dto.ReserveRequest;
import com.tanishmohanta.inventory_service.entity.Reservation;
import com.tanishmohanta.inventory_service.repository.InventoryRepository;
import com.tanishmohanta.inventory_service.service.InventoryService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryServiceApplicationTests {
    private final InventoryRepository db = mock(InventoryRepository.class);
    private final InventoryService service = new InventoryService(db);

    @Test void retryKeepsTheOriginalPrice() {
        when(db.reservation("id")).thenReturn(Optional.of(new Reservation("id","pen",2,120)));
        assertEquals(120, service.reserve(new ReserveRequest("id","pen",2)).priceCents());
        verify(db, never()).decrement(anyString(), anyInt());
    }

    @Test void insufficientStockCreatesNoReservation() {
        var error = assertThrows(ResponseStatusException.class,
                () -> service.reserve(new ReserveRequest("id","pen",2)));
        assertEquals(409, error.getStatusCode().value());
        verify(db, never()).save(any());
    }
}
