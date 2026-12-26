package com.tomato.live.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

@Service
public class PaymentSignatureService {

    private static final long TIMESTAMP_TOLERANCE_SECONDS = 300;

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
            byte[] expectedHash = calculateHmac(payload);
            byte[] receivedHash = HexFormat.of().parseHex(receivedSignature);

            return MessageDigest.isEqual(expectedHash, receivedHash);
        } catch (Exception exception) {
            return false;
        }
    }

    public boolean isValidTimestampSignature(
            String payload,
            String signatureHeader
    ) {
        if (payload == null || signatureHeader == null
                || signatureHeader.isBlank()) {
            return false;
        }

        try {
            String timestampValue = null;
            String signatureValue = null;

            for (String part : signatureHeader.split(",")) {
                String value = part.trim();

                if (value.startsWith("t=")) {
                    if (timestampValue != null) {
                        return false;
                    }
                    timestampValue = value.substring(2);
                } else if (value.startsWith("v1=")) {
                    if (signatureValue != null) {
                        return false;
                    }
                    signatureValue = value.substring(3);
                }
            }

            if (timestampValue == null || signatureValue == null
                    || timestampValue.isBlank() || signatureValue.isBlank()) {
                return false;
            }

            long timestamp = Long.parseLong(timestampValue);
            long now = Instant.now().getEpochSecond();

            if (timestamp < now - TIMESTAMP_TOLERANCE_SECONDS
                    || timestamp > now + TIMESTAMP_TOLERANCE_SECONDS) {
                return false;
            }

            byte[] expectedHash = calculateHmac(timestamp + "." + payload);
            byte[] receivedHash = HexFormat.of().parseHex(signatureValue);

            return MessageDigest.isEqual(expectedHash, receivedHash);

        } catch (Exception exception) {
            return false;
        }
    }

    private byte[] calculateHmac(String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");

        mac.init(new SecretKeySpec(
                webhookSecret.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
        ));

        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }
}
