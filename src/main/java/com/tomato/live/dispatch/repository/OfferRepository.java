package com.tomato.live.dispatch.repository;

import com.tomato.live.dispatch.entity.Offer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OfferRepository extends JpaRepository<Offer, String> {

    List<Offer> findByRiderIdAndState(String riderId, String state);

    List<Offer> findByOrderId(String orderId);
}
