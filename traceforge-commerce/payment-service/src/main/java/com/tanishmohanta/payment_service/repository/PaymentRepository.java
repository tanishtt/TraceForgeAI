package com.tanishmohanta.payment_service.repository;

import com.tanishmohanta.payment_service.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, String> {
    @Modifying
    @Query(value = """
            INSERT INTO payments (order_id, amount_cents) VALUES (:orderId, :amount)
            ON CONFLICT (order_id) DO NOTHING
            """, nativeQuery = true)
    void insertOnce(String orderId, long amount);
}
