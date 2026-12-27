package com.tomato.live.dispatch.service;

import com.tomato.live.dispatch.entity.Offer;
import com.tomato.live.dispatch.repository.OfferRepository;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class DispatchRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(DispatchRetryScheduler.class);

    private final OfferRepository offerRepository;
    private final LiveOrderRepository orderRepository;
    private final DispatchService dispatchService;

    public DispatchRetryScheduler(
            OfferRepository offerRepository,
            LiveOrderRepository orderRepository,
            DispatchService dispatchService
    ) {
        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.dispatchService = dispatchService;
    }

    @Scheduled(fixedDelay = 2000)
    public void retryDispatch() {
        try {
            LocalDateTime now = LocalDateTime.now();

            log.debug("Dispatch retry started");

            List<Offer> expiredOffers =
                    offerRepository.findByStateAndExpiresAtLessThanEqual("PENDING", now);

            Set<String> orderIds = new HashSet<>();

            for (Offer offer : expiredOffers) {
                orderIds.add(offer.getOrderId());
            }

            List<LiveOrder> readyOrders =
                    orderRepository.findByStatusAndRiderIdIsNull(OrderStatus.READY);

            for (LiveOrder order : readyOrders) {
                orderIds.add(order.getId());
            }

            for (String orderId : orderIds) {
                try {
                    log.info("Dispatch retry processing order {}", orderId);
                    dispatchService.dispatchNext(orderId);
                } catch (Exception exception) {
                    log.error(
                            "Dispatch retry failed for order {}. Error: {}",
                            orderId,
                            exception.getMessage(),
                            exception
                    );
                }
            }

        } catch (Exception exception) {
            log.error(
                    "Dispatch scheduler failed before processing orders. Error: {}",
                    exception.getMessage(),
                    exception
            );
        }
    }
}