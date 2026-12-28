package com.tanishmohanta.inventory_service.service;

import com.tanishmohanta.inventory_service.dto.InventoryDto;
import com.tanishmohanta.inventory_service.dto.ReservationDto;
import com.tanishmohanta.inventory_service.dto.ReserveRequest;
import com.tanishmohanta.inventory_service.entity.Reservation;
import com.tanishmohanta.inventory_service.repository.InventoryRepository;
import com.tanishmohanta.inventory_service.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class InventoryService {
    private final InventoryRepository stock;
    private final ReservationRepository reservations;

    private void validate(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{1,80}"))
            throw new ResponseStatusException(BAD_REQUEST, "Invalid SKU or order ID");
    }

    @Transactional
    public InventoryDto supply(InventoryDto item) {
        validate(item.sku());
        if (item.quantity() < 0 || item.priceCents() < 1 || item.priceCents() > 1_000_000_000L)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid quantity or price");
        stock.replace(item.sku(), item.quantity(), item.priceCents());
        return item;
    }

    public InventoryDto find(String sku) {
        validate(sku);
        var item = stock.findById(sku).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        return new InventoryDto(item.getSku(), item.getQuantity(), item.getPriceCents());
    }

    @Transactional
    public ReservationDto reserve(ReserveRequest request) {
        validate(request.orderId());
        validate(request.sku());
        if (request.quantity() <= 0) throw new ResponseStatusException(BAD_REQUEST);
        reservations.lockOrder(request.orderId());//arbitrary advisory lock to serialize retries for the same order ID, even if no reservation row exists yet
        var existing = reservations.findById(request.orderId());
        if (existing.isPresent()) {
            Reservation first = existing.get();
            if (!first.getSku().equals(request.sku()) || first.getQuantity() != request.quantity())
                throw new ResponseStatusException(CONFLICT, "Order already reserved with different details");
            return response(first);
        }

        var item = stock.findLockedBySku(request.sku())
                .filter(row -> row.getQuantity() >= request.quantity())
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "Stock unavailable"));
        // Hibernate flushes the locked stock change and the reservation in the same transaction.
        item.deduct(request.quantity());
        return response(reservations.save(new Reservation(request.orderId(), request.sku(),
                request.quantity(), item.getPriceCents())));
    }

    private ReservationDto response(Reservation row) {
        return new ReservationDto(row.getOrderId(), row.getSku(), row.getQuantity(), row.getPriceCents());
    }
}
