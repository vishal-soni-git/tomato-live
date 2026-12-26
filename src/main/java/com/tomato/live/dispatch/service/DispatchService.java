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
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.LocalDateTime;
import java.util.ArrayList;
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
    private final StringRedisTemplate redisTemplate;

    @Value("${tomato.dispatch-radius-km:8}")
    private double dispatchRadiusKm;

    public DispatchService(
            ActorRepository actorRepository,
            LiveOrderRepository orderRepository,
            OfferRepository offerRepository,
            StringRedisTemplate redisTemplate
    ) {
        this.actorRepository = actorRepository;
        this.orderRepository = orderRepository;
        this.offerRepository = offerRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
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

        // Find nearby rider IDs using the Redis GEO index.
        GeoResults<GeoLocation<String>> nearbyResults =
                redisTemplate.opsForGeo().radius(
                        "RIDER:GEO",
                        new Circle(
                                new Point(order.getLng(), order.getLat()),
                                new Distance(dispatchRadiusKm, Metrics.KILOMETERS)
                        )
                );

        List<String> nearbyRiderIds = new ArrayList<>();

        if (nearbyResults != null) {
            nearbyResults.getContent().forEach(result ->
                    nearbyRiderIds.add(result.getContent().getName())
            );
        }

        List<Actor> riders = new ArrayList<>();
        actorRepository.findAllById(nearbyRiderIds).forEach(riders::add);

        List<Actor> sortedRiders = riders.stream()
                .filter(rider -> !triedRiders.contains(rider.getId()))
                .filter(rider -> rider.getLat() != null && rider.getLng() != null)
                .filter(rider -> distanceInKm(
                        order.getLat(), order.getLng(),
                        rider.getLat(), rider.getLng()
                ) <= dispatchRadiusKm)
                .sorted(Comparator.comparingDouble(rider -> distanceInKm(
                        order.getLat(), order.getLng(),
                        rider.getLat(), rider.getLng()
                )))
                .toList();

        for (Actor candidate : sortedRiders) {

            // Serialize capacity checks for this rider across different orders.
            Actor lockedRider = actorRepository.findByIdForUpdate(candidate.getId())
                    .orElse(null);

            if (lockedRider == null
                    || !"RIDER".equalsIgnoreCase(lockedRider.getRole())
                    || lockedRider.getLat() == null
                    || lockedRider.getLng() == null
                    || lockedRider.getLastSeen() == null
                    || !lockedRider.getLastSeen().isAfter(now.minusSeconds(60))
                    || lockedRider.getCapacity() == null
                    || lockedRider.getCapacity() <= 0) {
                continue;
            }

            double distance = distanceInKm(
                    order.getLat(), order.getLng(),
                    lockedRider.getLat(), lockedRider.getLng()
            );

            if (distance > dispatchRadiusKm || !hasCapacity(lockedRider, now)) {
                continue;
            }

            Offer offer = new Offer();
            offer.setId(UUID.randomUUID().toString());
            offer.setOrderId(orderId);
            offer.setRiderId(lockedRider.getId());
            offer.setState("PENDING");
            offer.setExpiresAt(now.plusSeconds(30));

            offerRepository.save(offer);
            return;
        }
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
