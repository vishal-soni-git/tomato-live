package com.tomato.live.support.dto;

import jakarta.validation.constraints.NotBlank;

public record SupportAskRequest(
        @NotBlank String orderId,
        @NotBlank String question
) {}
