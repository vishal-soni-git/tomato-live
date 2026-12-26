package com.tomato.live.payment.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentSignatureServiceTest {

    private static final String SECRET = "test-webhook-secret";
    private static final String PAYLOAD =
            "{\"id\":\"evt-123\",\"type\":\"payment.succeeded\"}";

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
                "{\"id\":\"evt-456\"}",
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

    @Test
    void acceptsValidTimestampSignature() throws Exception {
        long timestamp = Instant.now().getEpochSecond();

        String header = timestampHeader(timestamp, PAYLOAD);

        assertTrue(signatureService.isValidTimestampSignature(PAYLOAD, header));
    }

    @Test
    void rejectsTimestampSignatureForModifiedPayload() throws Exception {
        long timestamp = Instant.now().getEpochSecond();

        String header = timestampHeader(timestamp, PAYLOAD);

        assertFalse(signatureService.isValidTimestampSignature(
                "{\"id\":\"modified\"}",
                header
        ));
    }

    @Test
    void rejectsExpiredTimestampSignature() throws Exception {
        long timestamp = Instant.now().getEpochSecond() - 301;

        String header = timestampHeader(timestamp, PAYLOAD);

        assertFalse(signatureService.isValidTimestampSignature(PAYLOAD, header));
    }

    @Test
    void rejectsFutureTimestampSignature() throws Exception {
        long timestamp = Instant.now().getEpochSecond() + 301;

        String header = timestampHeader(timestamp, PAYLOAD);

        assertFalse(signatureService.isValidTimestampSignature(PAYLOAD, header));
    }

    @Test
    void rejectsMalformedTimestampHeader() {
        assertFalse(signatureService.isValidTimestampSignature(
                PAYLOAD,
                "invalid-header"
        ));

        assertFalse(signatureService.isValidTimestampSignature(
                PAYLOAD,
                "t=123"
        ));

        assertFalse(signatureService.isValidTimestampSignature(
                PAYLOAD,
                "t=123,v1=not-hex"
        ));
    }

    private String timestampHeader(long timestamp, String payload)
            throws Exception {
        String signedPayload = timestamp + "." + payload;

        return "t=" + timestamp + ",v1=" + generateSignature(signedPayload);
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
