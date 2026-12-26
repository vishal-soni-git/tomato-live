package com.tomato.live.support.tool;

import com.tomato.live.tracking.service.TrackingService;
import org.springframework.stereotype.Component;

@Component
public class OrderTrackingTool {

    private final TrackingService trackingService;

    public OrderTrackingTool(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    public TrackingService.TrackingUpdate execute(
            String orderId,
            String customerId
    ) {
        return trackingService.getTrackingUpdate(orderId, customerId);
    }
}
