package com.tanishmohanta.inventory_service.dto;

public record ReserveRequest(String orderId, String sku, int quantity) {}
