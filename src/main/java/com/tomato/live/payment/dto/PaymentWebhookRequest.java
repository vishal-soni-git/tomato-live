package com.tomato.live.payment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentWebhookRequest(
        String eventId,
        String orderId,
        BigDecimal amount,
        String status
) {
}
