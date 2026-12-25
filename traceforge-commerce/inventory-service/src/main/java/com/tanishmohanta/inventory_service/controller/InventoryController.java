package com.tanishmohanta.inventory_service.controller;

import com.tanishmohanta.inventory_service.dto.ReserveRequest;
import com.tanishmohanta.inventory_service.entity.Inventory;
import com.tanishmohanta.inventory_service.entity.Reservation;
import com.tanishmohanta.inventory_service.service.InventoryService;
import org.springframework.web.bind.annotation.*;

@RestController
public class InventoryController {
    private final InventoryService service;

    public InventoryController(InventoryService service) {
        this.service = service;
    }

    @PutMapping("/inventory")
    public Inventory supply(@RequestBody Inventory item) {
        return service.supply(item);
    }

    @GetMapping("/inventory/{sku}")
    public Inventory find(@PathVariable String sku) {
        return service.find(sku);
    }

    @PostMapping("/checkout")
    public Reservation reserve(@RequestBody ReserveRequest request) {
        return service.reserve(request);
    }
}
