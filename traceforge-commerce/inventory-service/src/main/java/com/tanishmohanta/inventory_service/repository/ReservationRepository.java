package com.tanishmohanta.inventory_service.repository;

import com.tanishmohanta.inventory_service.entity.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReservationRepository extends JpaRepository<Reservation, String> {
    // Serialize retries even when a reservation row does not yet exist.
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtext(:orderId))", nativeQuery = true)
    int lockOrder(String orderId);
}
