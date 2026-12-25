package com.tomato.live.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
public class PaymentSignatureService {

    private final String webhookSecret;

    public PaymentSignatureService(
            @Value("${tomato.webhook-secret}") String webhookSecret
    ) {
        this.webhookSecret = webhookSecret;
    }

    public boolean isValidSignature(String payload, String receivedSignature) {
        if (payload == null || receivedSignature == null
                || receivedSignature.isBlank()) {
            return false;
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA256");

            SecretKeySpec secretKey = new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"
            );

            mac.init(secretKey);

            byte[] expectedHash = mac.doFinal(
                    payload.getBytes(StandardCharsets.UTF_8)
            );

            byte[] receivedHash;

            try {
                receivedHash = HexFormat.of().parseHex(receivedSignature);
            } catch (IllegalArgumentException exception) {
                return false;
            }

            return MessageDigest.isEqual(expectedHash, receivedHash);

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to verify payment signature.",
                    exception
            );
        }
    }
}
