package com.tanishmohanta.order_service.entity;

public record Order(String id, String sku, int quantity, long amountCents, String status) {}
