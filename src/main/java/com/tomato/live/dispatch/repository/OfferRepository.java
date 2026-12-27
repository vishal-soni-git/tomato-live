 package com.tomato.live.dispatch.repository;

import com.tomato.live.dispatch.entity.Offer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OfferRepository extends JpaRepository<Offer, String> {

    List<Offer> findByRiderIdAndState(String riderId, String state);

    List<Offer> findByRiderIdAndStateAndExpiresAtAfter(
            String riderId, String state, LocalDateTime now
    );

    List<Offer> findByOrderId(String orderId);

    List<Offer> findByStateAndExpiresAtLessThanEqual(
            String state, LocalDateTime now
    );

    long countByRiderIdAndStateAndExpiresAtAfter(
            String riderId, String state, LocalDateTime now
    );

    @Query(
            value = "SELECT * FROM offers WHERE id = :offerId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Offer> findByIdForUpdate(
            @Param("offerId") String offerId
    );

    @Modifying
    @Query("UPDATE Offer o SET o.state = 'CANCELLED' " +
            "WHERE o.orderId = :orderId AND o.state = 'PENDING' " +
            "AND o.id <> :acceptedOfferId")
    int cancelOtherPendingOffers(
            @Param("orderId") String orderId,
            @Param("acceptedOfferId") String acceptedOfferId
    );
}