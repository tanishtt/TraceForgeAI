package com.tanishmohanta.inventory_service.service;

import com.tanishmohanta.inventory_service.dto.ReserveRequest;
import com.tanishmohanta.inventory_service.entity.Inventory;
import com.tanishmohanta.inventory_service.entity.Reservation;
import com.tanishmohanta.inventory_service.repository.InventoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
public class InventoryService {
    private final InventoryRepository repository;

    public InventoryService(InventoryRepository repository) {
        this.repository = repository;
    }

    private void validate(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{1,80}"))
            throw new ResponseStatusException(BAD_REQUEST, "Invalid SKU or order ID");
    }

    public Inventory supply(Inventory item) {
        validate(item.sku());
        if (item.quantity() < 0 || item.priceCents() < 1 || item.priceCents() > 1_000_000_000L)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid quantity or price");
        repository.replace(item);
        return item;
    }

    public Inventory find(String sku) {
        validate(sku);
        return repository.find(sku).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Transactional
    public Reservation reserve(ReserveRequest request) {
        validate(request.orderId());
        validate(request.sku());
        if (request.quantity() <= 0) throw new ResponseStatusException(BAD_REQUEST);
        repository.lockOrder(request.orderId());
        var existing = repository.reservation(request.orderId());
        if (existing.isPresent()) {
            Reservation first = existing.get();
            if (!first.sku().equals(request.sku()) || first.quantity() != request.quantity())
                throw new ResponseStatusException(CONFLICT, "Order already reserved with different details");
            return first;
        }
        long price = repository.decrement(request.sku(), request.quantity())
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "Stock unavailable"));
        var result = new Reservation(request.orderId(), request.sku(), request.quantity(), price);
        repository.save(result);
        return result;
    }
}
