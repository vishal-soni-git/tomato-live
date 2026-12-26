package com.tomato.live.tracking.service;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TrackingServiceTest {

    @Mock
    private LiveOrderRepository orderRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    private TrackingService trackingService;
    private LiveOrder order;

    @BeforeEach
    void setUp() {
        trackingService = new TrackingService(orderRepository, redisTemplate);

        order = new LiveOrder();
        order.setId("order-123");
        order.setCustomerId("customer-123");
        order.setRestaurantId("restaurant-123");
        order.setStatus(OrderStatus.PICKED_UP);
        order.setTotal(new BigDecimal("149.50"));
        order.setLat(27.1767);
        order.setLng(78.0081);
        order.setRiderId("rider-123");

    }

    @Test
    void returnsCurrentRiderLocationAndEta() {
        when(orderRepository.findById("order-123"))
                .thenReturn(Optional.of(order));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("RIDER:LOCATION:rider-123"))
                .thenReturn(Map.of(
                        "lat", "27.1767",
                        "lng", "78.0081",
                        "updatedAt", "2026-12-26T10:00:00"
                ));

        TrackingService.TrackingUpdate result =
                trackingService.getTrackingUpdate("order-123", "customer-123");

        assertEquals("rider-123", result.riderId());
        assertEquals(27.1767, result.riderLat());
        assertEquals(78.0081, result.riderLng());
        assertEquals(0, result.etaMinutes());
        assertNotNull(result.locationUpdatedAt());
    }

    @Test
    void returnsUnavailableLocationWhenRedisEntryHasExpired() {
        when(orderRepository.findById("order-123"))
                .thenReturn(Optional.of(order));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("RIDER:LOCATION:rider-123"))
                .thenReturn(Map.of());

        TrackingService.TrackingUpdate result =
                trackingService.getTrackingUpdate("order-123", "customer-123");

        assertEquals("rider-123", result.riderId());
        assertNull(result.riderLat());
        assertNull(result.riderLng());
        assertNull(result.etaMinutes());
        assertNull(result.locationUpdatedAt());
    }

    @Test
    void doesNotQueryRedisWhenOrderHasNoAssignedRider() {
        when(orderRepository.findById("order-123"))
                .thenReturn(Optional.of(order));
        order.setRiderId(null);

        TrackingService.TrackingUpdate result =
                trackingService.getTrackingUpdate("order-123", "customer-123");

        assertNull(result.riderId());
        assertNull(result.riderLat());
        assertNull(result.etaMinutes());

        verifyNoInteractions(redisTemplate);
    }

    @Test
    void rejectsTrackingWhenCustomerDoesNotOwnOrder() {
        when(orderRepository.findById("order-123"))
                .thenReturn(Optional.of(order));
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> trackingService.getTrackingUpdate(
                        "order-123", "another-customer"
                )
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void returnsNotFoundForUnknownOrder() {
        when(orderRepository.findById("missing-order"))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> trackingService.getTrackingUpdate(
                        "missing-order", "customer-123"
                )
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verifyNoInteractions(redisTemplate);
    }
}
