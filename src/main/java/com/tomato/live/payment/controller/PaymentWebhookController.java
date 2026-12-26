package com.tomato.live.payment.controller;

import tools.jackson.databind.json.JsonMapper;
import com.tomato.live.payment.dto.PaymentSucceededWebhookRequest;
import com.tomato.live.payment.dto.PaymentWebhookRequest;
import com.tomato.live.payment.service.PaymentSignatureService;
import com.tomato.live.payment.service.PaymentWebhookService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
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

    @PostMapping("/api/payments/webhook")
    public ResponseEntity<?> handleEvaluatorPaymentWebhook(
            @RequestHeader(value = "X-Signature", required = false)
            String signature,
            @RequestBody String rawPayload
    ) {
        if (!signatureService.isValidTimestampSignature(rawPayload, signature)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid payment webhook signature."
            );
        }

        try {
            PaymentSucceededWebhookRequest request = objectMapper.readValue(
                    rawPayload,
                    PaymentSucceededWebhookRequest.class
            );

            if (request == null
                    || !"payment.succeeded".equals(request.type())
                    || request.data() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid payment webhook event."
                );
            }

            PaymentWebhookRequest paymentRequest = new PaymentWebhookRequest(
                    request.id(),
                    request.data().orderId(),
                    request.data().amount(),
                    "PAID"
            );

            boolean processed = webhookService.processPayment(paymentRequest);

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "processed", processed,
                    "message", processed
                            ? "Payment processed successfully."
                            : "Duplicate webhook ignored."
            ));

        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid payment webhook payload."
            );
        }
    }

    @PostMapping("/api/webhooks/payment")
    public ResponseEntity<?> handleLegacyPaymentWebhook(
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

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "processed", processed,
                    "message", processed
                            ? "Payment processed successfully."
                            : "Duplicate webhook ignored."
            ));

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
