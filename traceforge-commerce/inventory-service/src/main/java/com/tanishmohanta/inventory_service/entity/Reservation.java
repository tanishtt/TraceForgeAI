package com.tanishmohanta.inventory_service.entity;

public record Reservation(String orderId, String sku, int quantity, long priceCents) {}
