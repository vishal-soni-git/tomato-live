package com.tomato.live.support.dto;

import com.tomato.live.tracking.service.TrackingService;

import java.time.LocalDateTime;
import java.util.List;

public record SupportAnswer(
        String orderId,
        String intent,
        String answer,
        String status,
        String likelyDelayStage,
        TrackingService.TrackingUpdate tracking,
        List<OrderTimelineItem> timeline,
        String clarification
) {
    public record OrderTimelineItem(
            String status,
            LocalDateTime occurredAt
    ) {}
}
