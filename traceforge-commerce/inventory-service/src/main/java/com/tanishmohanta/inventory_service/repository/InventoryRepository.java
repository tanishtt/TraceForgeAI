package com.tanishmohanta.inventory_service.repository;

import com.tanishmohanta.inventory_service.entity.Inventory;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface InventoryRepository extends JpaRepository<Inventory, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Inventory> findLockedBySku(String sku);

    @Modifying
    @Query(value = """
            INSERT INTO stock (sku, quantity, price_cents) VALUES (:sku, :quantity, :price)
            ON CONFLICT (sku) DO UPDATE SET quantity = excluded.quantity, price_cents = excluded.price_cents
            """, nativeQuery = true)
    void replace(String sku, int quantity, long price);
}
