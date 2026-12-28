package com.tanishmohanta.order_service.repository;

import com.tanishmohanta.order_service.entity.Order;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface OrderRepository extends JpaRepository<Order, String> {
    Optional<Order> findByRequestKey(String requestKey);

    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO orders (id, request_key, sku, quantity, status)
            VALUES (:id, :key, :sku, :quantity, 'PENDING')
            ON CONFLICT (request_key) DO NOTHING
            """, nativeQuery = true)
    int create(String id, String key, String sku, int quantity);

    @Transactional
    @Modifying
    @Query("update PurchaseOrder o set o.amountCents = :amount, o.status = 'RESERVED' where o.id = :id")
    void reserve(String id, long amount);

    @Transactional
    @Modifying
    @Query("update PurchaseOrder o set o.status = :status where o.id = :id")
    void status(String id, String status);
}
