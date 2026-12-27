package com.tomato.live.support.service;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.entity.OrderEvent;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.support.dto.SupportAnswer;
import com.tomato.live.support.tool.OrderLookupTool;
import com.tomato.live.support.tool.OrderTrackingTool;
import com.tomato.live.tracking.service.TrackingService;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class SupportService {

    private final OrderLookupTool orderLookupTool;
    private final OrderTrackingTool orderTrackingTool;

    public SupportService(
            OrderLookupTool orderLookupTool,
            OrderTrackingTool orderTrackingTool
    ) {
        this.orderLookupTool = orderLookupTool;
        this.orderTrackingTool = orderTrackingTool;
    }

    public SupportAnswer answer(
            String orderId,
            String customerId,
            String question
    ) {

        // Tool call 1: Retrieve order details and event timeline.
        OrderLookupTool.OrderData orderData =
                orderLookupTool.execute(orderId, customerId);

        LiveOrder order = orderData.order();

        // Tool call 2: Retrieve rider location and delivery ETA.
        TrackingService.TrackingUpdate tracking =
                orderTrackingTool.execute(orderId, customerId);

        String normalizedQuestion = question.toLowerCase(Locale.ROOT);

        boolean asksAboutDelay = isDelayQuestion(normalizedQuestion);

        List<SupportAnswer.OrderTimelineItem> timeline =
                orderData.timeline()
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

    private boolean isDelayQuestion(String question) {
        return List.of(
                "late",
                "delay",
                "delayed",
                "slow",
                "taking long",
                "taking too long",
                "not arrived",
                "not delivered",
                "still waiting",
                "stuck",
                "overdue",
                "hasn't arrived",
                "hasnt arrived",
                "hasn't been delivered",
                "hasnt been delivered"
        ).stream().anyMatch(question::contains);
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
