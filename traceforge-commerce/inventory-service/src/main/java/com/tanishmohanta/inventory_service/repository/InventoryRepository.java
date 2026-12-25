package com.tanishmohanta.inventory_service.repository;

import com.tanishmohanta.inventory_service.entity.Inventory;
import com.tanishmohanta.inventory_service.entity.Reservation;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class InventoryRepository {
    private final JdbcClient db;

    public InventoryRepository(JdbcClient db) {
        this.db = db;
    }

    public void replace(Inventory item) {
        db.sql("""
            INSERT INTO stock (sku, quantity, price_cents) VALUES (?, ?, ?)
            ON CONFLICT (sku) DO UPDATE SET quantity = excluded.quantity, price_cents = excluded.price_cents
            """).params(item.sku(), item.quantity(), item.priceCents()).update();
    }

    public Optional<Inventory> find(String sku) {
        return db.sql("SELECT * FROM stock WHERE sku = ?").param(sku).query(Inventory.class).optional();
    }

    public Optional<Reservation> reservation(String id) {
        return db.sql("SELECT * FROM reservations WHERE order_id = ?")
                .param(id).query(Reservation.class).optional();
    }

    public void lockOrder(String id) {
        // Serialize retries before checking whether the first request already reserved stock.
        db.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param(id).query((rs, row) -> true).single();
    }

    public Optional<Long> decrement(String sku, int quantity) {
        return db.sql("""
            UPDATE stock SET quantity = quantity - ?
            WHERE sku = ? AND quantity >= ? RETURNING price_cents
            """).params(quantity, sku, quantity).query(Long.class).optional();
    }

    public void save(Reservation r) {
        db.sql("INSERT INTO reservations (order_id, sku, quantity, price_cents) VALUES (?, ?, ?, ?)")
                .params(r.orderId(), r.sku(), r.quantity(), r.priceCents()).update();
    }
}
