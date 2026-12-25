package com.tomato.live.dispatch.service;

import com.tomato.live.actor.entity.Actor;
import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.dispatch.entity.Offer;
import com.tomato.live.dispatch.repository.OfferRepository;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
public class DispatchWorker {

    private final ActorRepository actorRepository;
    private final LiveOrderRepository orderRepository;
    private final OfferRepository offerRepository;

    @Value("${tomato.dispatch-radius-km:8}")
    private double dispatchRadiusKm;

    public DispatchWorker(
            ActorRepository actorRepository,
            LiveOrderRepository orderRepository,
            OfferRepository offerRepository
    ) {
        this.actorRepository = actorRepository;
        this.orderRepository = orderRepository;
        this.offerRepository = offerRepository;
    }

    @KafkaListener(topics = "order-ready", groupId = "tomato-dispatch-v1")
    @Transactional
    public void dispatchOrder(String orderId) {

        if (!offerRepository.findByOrderId(orderId).isEmpty()) {
            return;
        }

        LiveOrder order = orderRepository.findById(orderId).orElse(null);

        if (order == null || order.getStatus() != OrderStatus.READY) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();

        List<Actor> riders =
                actorRepository.findByRoleAndLatIsNotNullAndLngIsNotNullAndLastSeenAfter(
                        "RIDER", now.minusMinutes(2)
                );

        for (Actor rider : riders) {

            if (rider.getCapacity() == null || rider.getCapacity() <= 0) {
                continue;
            }

            double distance = distanceInKm(
                    order.getLat(), order.getLng(),
                    rider.getLat(), rider.getLng()
            );

            if (distance > dispatchRadiusKm) {
                continue;
            }

            long activeOrders = orderRepository.countByRiderIdAndStatusIn(
                    rider.getId(),
                    List.of(OrderStatus.READY, OrderStatus.PICKED_UP)
            );

            long pendingOffers =
                    offerRepository.countByRiderIdAndStateAndExpiresAtAfter(
                            rider.getId(), "PENDING", now
                    );

            if (activeOrders + pendingOffers >= rider.getCapacity()) {
                continue;
            }

            Offer offer = new Offer();
            offer.setId(UUID.randomUUID().toString());
            offer.setOrderId(orderId);
            offer.setRiderId(rider.getId());
            offer.setState("PENDING");
            offer.setExpiresAt(now.plusSeconds(30));

            offerRepository.save(offer);
        }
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
