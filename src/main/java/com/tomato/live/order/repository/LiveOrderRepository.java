package com.tomato.live.order.repository;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LiveOrderRepository extends JpaRepository<LiveOrder, String> {

    List<LiveOrder> findByCustomerId(String customerId);

    List<LiveOrder> findByRestaurantId(String restaurantId);

    List<LiveOrder> findByStatusAndRiderIdIsNull(OrderStatus status);

    @Query(value = "SELECT * FROM orders_live WHERE id = :orderId FOR UPDATE", nativeQuery = true)
    Optional<LiveOrder> findByIdForUpdate(@Param("orderId") String orderId);

    long countByRiderIdAndStatusIn(String riderId, List<OrderStatus> statuses);
}
