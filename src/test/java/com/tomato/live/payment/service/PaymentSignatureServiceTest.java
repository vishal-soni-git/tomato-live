package com.tomato.live.payment.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentSignatureServiceTest {

    private static final String SECRET = "test-webhook-secret";
    private static final String PAYLOAD =
            "{\"eventId\":\"evt-123\",\"status\":\"PAID\"}";

    private PaymentSignatureService signatureService;

    @BeforeEach
    void setUp() {
        signatureService = new PaymentSignatureService(SECRET);
    }

    @Test
    void acceptsValidHmacSignature() throws Exception {
        String signature = generateSignature(PAYLOAD);

        assertTrue(signatureService.isValidSignature(PAYLOAD, signature));
    }

    @Test
    void rejectsSignatureForDifferentPayload() throws Exception {
        String signature = generateSignature(PAYLOAD);

        assertFalse(signatureService.isValidSignature(
                "{\"eventId\":\"evt-456\",\"status\":\"PAID\"}",
                signature
        ));
    }

    @Test
    void rejectsMalformedHexSignature() {
        assertFalse(signatureService.isValidSignature(PAYLOAD, "not-valid-hex"));
    }

    @Test
    void rejectsNullOrBlankInputs() {
        assertFalse(signatureService.isValidSignature(null, "abcd"));
        assertFalse(signatureService.isValidSignature(PAYLOAD, null));
        assertFalse(signatureService.isValidSignature(PAYLOAD, "  "));
    }

    private String generateSignature(String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                SECRET.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
        ));

        return HexFormat.of().formatHex(
                mac.doFinal(payload.getBytes(StandardCharsets.UTF_8))
        );
    }
}
