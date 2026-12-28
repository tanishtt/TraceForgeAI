package com.tanishmohanta.order_service.dto;

public record OrderDto(String id, String sku, int quantity, long amountCents, String status) {}
