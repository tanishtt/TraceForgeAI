package com.tanishmohanta.payment_service.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class Payment {
    @Id
    @Column(name = "order_id", nullable = false, length = 80)
    private String orderId;

    @Column(name = "amount_cents", nullable = false)
    private long amountCents;
}
