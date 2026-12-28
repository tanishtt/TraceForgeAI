package com.tanishmohanta.inventory_service.dto;

public record ReservationDto(String orderId, String sku, int quantity, long priceCents) {}
