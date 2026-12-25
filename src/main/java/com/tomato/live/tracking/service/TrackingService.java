package com.tomato.live.tracking.service;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.repository.LiveOrderRepository;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Map;

@Service
public class TrackingService {

    private static final double AVERAGE_SPEED_KMH = 20.0;

    private final LiveOrderRepository orderRepository;
    private final StringRedisTemplate redisTemplate;

    public TrackingService(
            LiveOrderRepository orderRepository,
            StringRedisTemplate redisTemplate
    ) {
        this.orderRepository = orderRepository;
        this.redisTemplate = redisTemplate;
    }

    public TrackingUpdate getTrackingUpdate(String orderId, String customerId) {

        LiveOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found"
                ));

        if (!order.getCustomerId().equals(customerId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You cannot track this order"
            );
        }

        Double riderLat = null;
        Double riderLng = null;
        Integer etaMinutes = null;
        LocalDateTime locationUpdatedAt = null;

        if (order.getRiderId() != null) {

            String key = "RIDER:LOCATION:" + order.getRiderId();

            Map<Object, Object> location =
                    redisTemplate.opsForHash().entries(key);

            if (!location.isEmpty()) {
                riderLat = Double.valueOf(location.get("lat").toString());
                riderLng = Double.valueOf(location.get("lng").toString());

                locationUpdatedAt = LocalDateTime.parse(
                        location.get("updatedAt").toString()
                );

                double distanceKm = calculateDistance(
                        riderLat, riderLng, order.getLat(), order.getLng()
                );

                etaMinutes = (int) Math.ceil(
                        distanceKm / AVERAGE_SPEED_KMH * 60
                );
            }
        }

        return new TrackingUpdate(
                order.getId(),
                order.getStatus().name(),
                order.getRiderId(),
                riderLat,
                riderLng,
                etaMinutes,
                locationUpdatedAt,
                LocalDateTime.now()
        );
    }

    private double calculateDistance(
            double lat1, double lng1,
            double lat2, double lng2
    ) {
        double earthRadiusKm = 6371.0;

        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);

        return earthRadiusKm * 2 * Math.atan2(
                Math.sqrt(a), Math.sqrt(1 - a)
        );
    }

    public record TrackingUpdate(
            String orderId,
            String status,
            String riderId,
            Double riderLat,
            Double riderLng,
            Integer etaMinutes,
            LocalDateTime locationUpdatedAt,
            LocalDateTime timestamp
    ) {}
}
