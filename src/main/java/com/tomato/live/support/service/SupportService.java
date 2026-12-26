package com.tomato.live.support.service;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.entity.OrderEvent;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import com.tomato.live.order.repository.OrderEventRepository;
import com.tomato.live.support.dto.SupportAnswer;
import com.tomato.live.tracking.service.TrackingService;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;

@Service
public class SupportService {

    private final LiveOrderRepository orderRepository;
    private final OrderEventRepository eventRepository;
    private final TrackingService trackingService;

    public SupportService(
            LiveOrderRepository orderRepository,
            OrderEventRepository eventRepository,
            TrackingService trackingService
    ) {
        this.orderRepository = orderRepository;
        this.eventRepository = eventRepository;
        this.trackingService = trackingService;
    }

    public SupportAnswer answer(String orderId, String customerId, String question) {

        LiveOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found"
                ));

        if (!order.getCustomerId().equals(customerId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You cannot access this order"
            );
        }

        String normalizedQuestion = question.toLowerCase(Locale.ROOT);

        boolean asksAboutDelay =
                normalizedQuestion.contains("late")
                || normalizedQuestion.contains("delay")
                || normalizedQuestion.contains("slow");

        TrackingService.TrackingUpdate tracking =
                trackingService.getTrackingUpdate(orderId, customerId);

        List<SupportAnswer.OrderTimelineItem> timeline =
                eventRepository.findByOrderIdOrderByOccurredAtAsc(orderId)
                        .stream()
                        .map(this::toTimelineItem)
                        .toList();

        String delayStage = classifyDelayStage(order);

        String intent = asksAboutDelay ? "DELAY_QUERY" : "ORDER_TRACKING";

        String answer;
        String clarification = null;

        if (asksAboutDelay) {
            answer = buildDelayAnswer(order, delayStage, tracking);
            clarification = "This is a stage-based assessment from current order data. "
                    + "A confirmed delay requires a promised delivery time or SLA.";
        } else {
            answer = buildTrackingAnswer(order, tracking);
        }

        return new SupportAnswer(
                order.getId(),
                intent,
                answer,
                order.getStatus().name(),
                delayStage,
                tracking,
                timeline,
                clarification
        );
    }

    private SupportAnswer.OrderTimelineItem toTimelineItem(OrderEvent event) {
        return new SupportAnswer.OrderTimelineItem(
                event.getStatus(),
                event.getOccurredAt()
        );
    }

    private String classifyDelayStage(LiveOrder order) {
        OrderStatus status = order.getStatus();

        if (status == OrderStatus.DELIVERED) {
            return "NO_ACTIVE_DELAY";
        }

        if (status == OrderStatus.CANCELLED) {
            return "ORDER_CANCELLED";
        }

        if (status == OrderStatus.PLACED
                || status == OrderStatus.ACCEPTED) {
            return "RESTAURANT_PREPARATION";
        }

        if (status == OrderStatus.READY && order.getRiderId() == null) {
            return "RIDER_ASSIGNMENT";
        }

        if (status == OrderStatus.READY) {
            return "WAITING_FOR_RIDER_PICKUP";
        }

        if (status == OrderStatus.PICKED_UP) {
            return "DELIVERY_IN_PROGRESS";
        }

        return "UNKNOWN";
    }

    private String buildTrackingAnswer(
            LiveOrder order,
            TrackingService.TrackingUpdate tracking
    ) {
        if (order.getStatus() == OrderStatus.DELIVERED) {
            return "Your order has been delivered.";
        }

        if (order.getStatus() == OrderStatus.CANCELLED) {
            return "Your order is cancelled.";
        }

        if (tracking.riderId() == null) {
            return "Your order status is " + order.getStatus()
                    + ". A rider has not been assigned yet.";
        }

        if (tracking.riderLat() == null || tracking.riderLng() == null) {
            return "Your order status is " + order.getStatus()
                    + ". A rider is assigned, but the latest location is unavailable.";
        }

        if (tracking.etaMinutes() == null) {
            return "Your order status is " + order.getStatus()
                    + ". Rider location is available, but ETA could not be calculated.";
        }

        return "Your order status is " + order.getStatus()
                + ". A rider is assigned and the estimated travel time is "
                + tracking.etaMinutes() + " minutes.";
    }

    private String buildDelayAnswer(
            LiveOrder order,
            String delayStage,
            TrackingService.TrackingUpdate tracking
    ) {
        return switch (delayStage) {
            case "NO_ACTIVE_DELAY" ->
                    "Your order is already delivered. There is no active delivery delay.";
            case "ORDER_CANCELLED" ->
                    "Your order is cancelled.";
            case "RESTAURANT_PREPARATION" ->
                    "Your order is currently at the restaurant preparation stage. "
                            + "The latest recorded status is " + order.getStatus() + ".";
            case "RIDER_ASSIGNMENT" ->
                    "Your order is marked READY, but no rider is assigned yet. "
                            + "The likely bottleneck is rider assignment.";
            case "WAITING_FOR_RIDER_PICKUP" ->
                    "A rider is assigned, but the order is still marked READY. "
                            + "The likely bottleneck is rider pickup.";
            case "DELIVERY_IN_PROGRESS" -> {
                if (tracking.etaMinutes() != null) {
                    yield "Your order has been picked up and is in transit. "
                            + "The current estimated travel time is "
                            + tracking.etaMinutes() + " minutes.";
                }
                yield "Your order has been picked up and is in transit. "
                        + "The latest rider location or ETA is unavailable.";
            }
            default ->
                    "I could not determine the current delay stage from the available order data.";
        };
    }
}
