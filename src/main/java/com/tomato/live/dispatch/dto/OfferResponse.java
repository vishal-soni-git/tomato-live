package com.tomato.live.dispatch.dto;

import java.time.LocalDateTime;

public record OfferResponse(
        String id,
        String orderId,
        String state,
        LocalDateTime expiresAt
) {
}
