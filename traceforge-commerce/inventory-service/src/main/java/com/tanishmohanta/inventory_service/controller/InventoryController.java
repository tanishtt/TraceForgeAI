package com.tanishmohanta.inventory_service.controller;

import com.tanishmohanta.inventory_service.dto.ReserveRequest;
import com.tanishmohanta.inventory_service.dto.InventoryDto;
import com.tanishmohanta.inventory_service.dto.ReservationDto;
import com.tanishmohanta.inventory_service.service.InventoryService;
import org.springframework.web.bind.annotation.*;

@lombok.extern.slf4j.Slf4j
@RestController
public class InventoryController {
    private final InventoryService service;

    public InventoryController(InventoryService service) {
        this.service = service;
    }

    @PutMapping("/inventory")
    public InventoryDto supply(@RequestBody InventoryDto item) {
        return service.supply(item);
    }

    @GetMapping("/inventory/{sku}")
    public InventoryDto find(@PathVariable String sku) {
        return service.find(sku);
    }

    @PostMapping("/checkout")
    public ReservationDto reserve(@RequestBody ReserveRequest request) {
        var result = service.reserve(request);
        log.info("Inventory confirmed orderId={}", result.orderId());
        return result;
    }
}
