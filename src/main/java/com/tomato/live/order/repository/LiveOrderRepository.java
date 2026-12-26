package com.tomato.live.order.repository;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LiveOrderRepository extends JpaRepository<LiveOrder, String> {

    List<LiveOrder> findByCustomerId(String customerId);

    List<LiveOrder> findByRestaurantId(String restaurantId);

    List<LiveOrder> findByStatusAndRiderIdIsNull(OrderStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM LiveOrder o WHERE o.id = :orderId")
    Optional<LiveOrder> findByIdForUpdate(@Param("orderId") String orderId);

    long countByRiderIdAndStatusIn(String riderId, List<OrderStatus> statuses);
}
