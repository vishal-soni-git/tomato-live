package com.tomato.live.dispatch;

import com.tomato.live.actor.entity.Actor;
import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.dispatch.entity.Offer;
import com.tomato.live.dispatch.repository.OfferRepository;
import com.tomato.live.dispatch.service.DispatchService;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("test")
@SpringBootTest
@TestPropertySource(properties = "spring.task.scheduling.enabled=false")
class DispatchConcurrencyIntegrationTest {

    @Autowired
    private ActorRepository actorRepository;

    @Autowired
    private LiveOrderRepository orderRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private DispatchService dispatchService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    void parallelDispatchMustNotExceedRiderCapacity() throws Exception {

        String riderId = UUID.randomUUID().toString();
        String firstOrderId = UUID.randomUUID().toString();
        String secondOrderId = UUID.randomUUID().toString();

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Actor rider = new Actor();
            rider.setId(riderId);
            rider.setRole("RIDER");
            rider.setCapacity(1);
            rider.setLat(27.1767);
            rider.setLng(78.0081);
            rider.setLastSeen(LocalDateTime.now());

            actorRepository.saveAndFlush(rider);

            redisTemplate.opsForGeo().add(
                    "RIDER:GEO",
                    new Point(78.0081, 27.1767),
                    riderId
            );

            saveReadyOrder(firstOrderId);
            saveReadyOrder(secondOrderId);

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<?> first = executor.submit(() -> {
                ready.countDown();
                start.await();
                dispatchService.dispatchNext(firstOrderId);
                return null;
            });

            Future<?> second = executor.submit(() -> {
                ready.countDown();
                start.await();
                dispatchService.dispatchNext(secondOrderId);
                return null;
            });

            ready.await();
            start.countDown();

            first.get();
            second.get();

            List<Offer> riderOffers =
                    offerRepository.findByRiderIdAndState(riderId, "PENDING");

            assertEquals(
                    1,
                    riderOffers.size(),
                    "A capacity-1 rider must not receive offers for two orders."
            );

        } finally {
            executor.shutdownNow();

            offerRepository.deleteAll(
                    offerRepository.findByOrderId(firstOrderId)
            );
            offerRepository.deleteAll(
                    offerRepository.findByOrderId(secondOrderId)
            );

            orderRepository.deleteById(firstOrderId);
            orderRepository.deleteById(secondOrderId);
            actorRepository.deleteById(riderId);
            redisTemplate.opsForGeo().remove("RIDER:GEO", riderId);
        }
    }

    @Test
    void staleRiderMustNotReceiveDispatchOffer() {

        String riderId = UUID.randomUUID().toString();
        String orderId = UUID.randomUUID().toString();

        try {
            Actor rider = new Actor();
            rider.setId(riderId);
            rider.setRole("RIDER");
            rider.setCapacity(2);
            rider.setLat(27.1767);
            rider.setLng(78.0081);
            rider.setLastSeen(LocalDateTime.now().minusSeconds(90));

            actorRepository.saveAndFlush(rider);

            // Rider remains in GEO, but the database location is stale.
            redisTemplate.opsForGeo().add(
                    "RIDER:GEO",
                    new Point(78.0081, 27.1767),
                    riderId
            );

            saveReadyOrder(orderId);

            dispatchService.dispatchNext(orderId);

            List<Offer> offers =
                    offerRepository.findByRiderIdAndState(riderId, "PENDING");

            assertEquals(
                    0,
                    offers.size(),
                    "A rider with location older than 60 seconds must not receive an offer."
            );

        } finally {
            offerRepository.deleteAll(
                    offerRepository.findByOrderId(orderId)
            );
            orderRepository.deleteById(orderId);
            actorRepository.deleteById(riderId);
            redisTemplate.opsForGeo().remove("RIDER:GEO", riderId);
        }
    }

    private void saveReadyOrder(String orderId) {
        LiveOrder order = new LiveOrder();
        order.setId(orderId);
        order.setCustomerId(UUID.randomUUID().toString());
        order.setRestaurantId(UUID.randomUUID().toString());
        order.setStatus(OrderStatus.READY);
        order.setPaid(true);
        order.setTotal(new BigDecimal("250.00"));
        order.setLat(27.1767);
        order.setLng(78.0081);

        orderRepository.saveAndFlush(order);
    }
}
