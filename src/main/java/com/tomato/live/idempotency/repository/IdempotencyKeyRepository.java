package com.tomato.live.idempotency.repository;

import com.tomato.live.idempotency.entity.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyKeyRepository
        extends JpaRepository<IdempotencyKey, String> {

    @Modifying
    @Query(value = """
            INSERT IGNORE INTO idempotency_keys (idem_key, order_id)
            VALUES (:key, :orderId)
            """, nativeQuery = true)
    int reserveKey(
            @Param("key") String key,
            @Param("orderId") String orderId
    );
}
