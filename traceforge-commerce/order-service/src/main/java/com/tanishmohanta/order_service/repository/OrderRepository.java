package com.tanishmohanta.order_service.repository;

import com.tanishmohanta.order_service.dto.CheckoutRequest;
import com.tanishmohanta.order_service.entity.Order;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {
    private final JdbcClient db;

    public OrderRepository(JdbcClient db) {
        this.db = db;
    }

    public boolean create(String id, String key, CheckoutRequest request) {
        return db.sql("""
            INSERT INTO orders (id, request_key, sku, quantity, status) VALUES (?, ?, ?, ?, 'PENDING')
            ON CONFLICT (request_key) DO NOTHING
            """).params(id, key, request.sku(), request.quantity()).update() == 1;
    }

    public Order byKey(String key) {
        return db.sql("SELECT * FROM orders WHERE request_key = ?").param(key).query(Order.class).single();
    }

    public Optional<Order> find(String id) {
        return db.sql("SELECT * FROM orders WHERE id = ?").param(id).query(Order.class).optional();
    }

    public void reserve(String id, long amount) {
        db.sql("UPDATE orders SET amount_cents = ?, status = 'RESERVED' WHERE id = ?")
                .params(amount, id).update();
    }

    public void status(String id, String status) {
        db.sql("UPDATE orders SET status = ? WHERE id = ?").params(status, id).update();
    }
}
