package com.tanishmohanta.payment_service.repository;

import com.tanishmohanta.payment_service.entity.Payment;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentRepository {
    private final JdbcClient db;

    public PaymentRepository(JdbcClient db) {
        this.db = db;
    }

    public void insertOnce(Payment payment) {
        db.sql("INSERT INTO payments (order_id, amount_cents) VALUES (?, ?) ON CONFLICT (order_id) DO NOTHING")
                .params(payment.orderId(), payment.amountCents()).update();
    }

    public Optional<Payment> find(String id) {
        return db.sql("SELECT * FROM payments WHERE order_id = ?").param(id).query(Payment.class).optional();
    }
}
