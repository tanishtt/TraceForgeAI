package com.tanishmohanta.inventory_service;

import com.tanishmohanta.inventory_service.dto.ReserveRequest;
import com.tanishmohanta.inventory_service.entity.Reservation;
import com.tanishmohanta.inventory_service.repository.InventoryRepository;
import com.tanishmohanta.inventory_service.service.InventoryService;
import java.util.Optional;
import com.tanishmohanta.inventory_service.repository.ReservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryServiceApplicationTests {
    private final InventoryRepository db = mock(InventoryRepository.class);
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final InventoryService service = new InventoryService(db, reservations);

    @Test void retryKeepsTheOriginalPrice() {
        when(reservations.findById("id")).thenReturn(Optional.of(new Reservation("id","pen",2,120)));
        assertEquals(120, service.reserve(new ReserveRequest("id","pen",2)).priceCents());
        verifyNoInteractions(db);
    }

    @Test void insufficientStockCreatesNoReservation() {
        var error = assertThrows(ResponseStatusException.class,
                () -> service.reserve(new ReserveRequest("id","pen",2)));
        assertEquals(409, error.getStatusCode().value());
        verify(reservations, never()).save(any());
    }
}
