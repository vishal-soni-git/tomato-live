package com.tomato.live.order.dto;

import java.math.BigDecimal;

public record OrderResponse(
        String id,
        String status,
        BigDecimal total
) {
}
