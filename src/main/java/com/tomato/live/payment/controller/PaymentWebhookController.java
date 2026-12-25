package com.tomato.live.payment.controller;

import tools.jackson.databind.json.JsonMapper;
import com.tomato.live.payment.dto.PaymentWebhookRequest;
import com.tomato.live.payment.service.PaymentSignatureService;
import com.tomato.live.payment.service.PaymentWebhookService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/webhooks")
public class PaymentWebhookController {

    private final PaymentSignatureService signatureService;
    private final PaymentWebhookService webhookService;
    private final JsonMapper objectMapper;

    public PaymentWebhookController(
            PaymentSignatureService signatureService,
            PaymentWebhookService webhookService,
            JsonMapper objectMapper
    ) {
        this.signatureService = signatureService;
        this.webhookService = webhookService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/payment")
    public ResponseEntity<?> handlePaymentWebhook(
            @RequestHeader(value = "X-Payment-Signature", required = false)
            String signature,
            @RequestBody String rawPayload
    ) {
        if (!signatureService.isValidSignature(rawPayload, signature)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid payment webhook signature."
            );
        }

        try {
            PaymentWebhookRequest request = objectMapper.readValue(
                    rawPayload,
                    PaymentWebhookRequest.class
            );

            boolean processed = webhookService.processPayment(request);

            return ResponseEntity.ok(
                    java.util.Map.of(
                            "success", true,
                            "processed", processed,
                            "message", processed
                                    ? "Payment processed successfully."
                                    : "Duplicate webhook ignored."
                    )
            );

        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid payment webhook payload."
            );
        }
    }
}
