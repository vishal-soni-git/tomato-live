package com.tomato.live.order.repository;

import com.tomato.live.order.entity.LiveOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LiveOrderRepository extends JpaRepository<LiveOrder, String> {

    List<LiveOrder> findByCustomerId(String customerId);

    List<LiveOrder> findByRestaurantId(String restaurantId);
}
