package com.tomato.live.idempotency.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {

    @Id
    @Column(name = "idem_key", length = 128)
    private String idemKey;

    @Column(name = "order_id", nullable = false, length = 64)
    private String orderId;

    public IdempotencyKey(String idemKey, String orderId) {
        this.idemKey = idemKey;
        this.orderId = orderId;
    }
}
