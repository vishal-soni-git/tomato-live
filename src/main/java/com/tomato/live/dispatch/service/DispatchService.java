package com.tomato.live.dispatch.service;

import com.tomato.live.actor.entity.Actor;
import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.dispatch.entity.Offer;
import com.tomato.live.dispatch.repository.OfferRepository;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class DispatchService {

    private final ActorRepository actorRepository;
    private final LiveOrderRepository orderRepository;
    private final OfferRepository offerRepository;

    @Value("${tomato.dispatch-radius-km:8}")
    private double dispatchRadiusKm;

    public DispatchService(
            ActorRepository actorRepository,
            LiveOrderRepository orderRepository,
            OfferRepository offerRepository
    ) {
        this.actorRepository = actorRepository;
        this.orderRepository = orderRepository;
        this.offerRepository = offerRepository;
    }

    @Transactional
    public void dispatchNext(String orderId) {

        LiveOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);

        if (order == null
                || order.getStatus() != OrderStatus.READY
                || order.getRiderId() != null) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        List<Offer> history = offerRepository.findByOrderId(orderId);

        Set<String> triedRiders = new HashSet<>();

        for (Offer offer : history) {
            triedRiders.add(offer.getRiderId());

            if ("PENDING".equals(offer.getState())) {
                if (offer.getExpiresAt().isAfter(now)) {
                    return;
                }

                offer.setState("EXPIRED");
                offerRepository.save(offer);
            }
        }

        List<Actor> riders =
                actorRepository.findByRoleAndLatIsNotNullAndLngIsNotNullAndLastSeenAfter(
                        "RIDER", now.minusMinutes(2)
                );

        Actor nextRider = riders.stream()
                .filter(rider -> !triedRiders.contains(rider.getId()))
                .filter(rider -> rider.getCapacity() != null && rider.getCapacity() > 0)
                .filter(rider -> distanceInKm(
                        order.getLat(), order.getLng(),
                        rider.getLat(), rider.getLng()
                ) <= dispatchRadiusKm)
                .filter(rider -> hasCapacity(rider, now))
                .min(Comparator.comparingDouble(rider -> distanceInKm(
                        order.getLat(), order.getLng(),
                        rider.getLat(), rider.getLng()
                )))
                .orElse(null);

        if (nextRider == null) {
            return;
        }

        Offer offer = new Offer();
        offer.setId(UUID.randomUUID().toString());
        offer.setOrderId(orderId);
        offer.setRiderId(nextRider.getId());
        offer.setState("PENDING");
        offer.setExpiresAt(now.plusSeconds(30));

        offerRepository.save(offer);
    }

    private boolean hasCapacity(Actor rider, LocalDateTime now) {

        long activeOrders = orderRepository.countByRiderIdAndStatusIn(
                rider.getId(),
                List.of(OrderStatus.READY, OrderStatus.PICKED_UP)
        );

        long pendingOffers =
                offerRepository.countByRiderIdAndStateAndExpiresAtAfter(
                        rider.getId(), "PENDING", now
                );

        return activeOrders + pendingOffers < rider.getCapacity();
    }

    private double distanceInKm(
            double lat1, double lon1,
            double lat2, double lon2
    ) {
        double earthRadius = 6371.0;

        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lon2 - lon1);

        double a = Math.sin(latDistance / 2) * Math.sin(latDistance / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2)
                * Math.sin(lonDistance / 2);

        return earthRadius * 2 * Math.atan2(
                Math.sqrt(a), Math.sqrt(1 - a)
        );
    }
}
