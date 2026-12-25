package com.fraudguard.backend.transaction;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RequestFingerprintTest {

    @Test
    void returns64CharLowercaseHex() {
        String hash = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", Map.of("V1", 0.5));
        assertThat(hash).matches("^[0-9a-f]{64}$");
    }

    @Test
    void amountScaleDoesNotChangeHash() {
        String a = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.0"),
                "INR", "IN", "dev-1", null);
        String b = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", null);
        String c = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10"),
                "INR", "IN", "dev-1", null);
        assertThat(a).isEqualTo(b).isEqualTo(c);
    }

    @Test
    void nullAndEmptyDeviceAndFeaturesMatch() {
        String a = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", null, null);
        String b = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "", Map.of());
        assertThat(a).isEqualTo(b);
    }

    @Test
    void featureKeyOrderDoesNotChangeHash() {
        Map<String, Double> first = new LinkedHashMap<>();
        first.put("V2", -0.25);
        first.put("V1", 1.5);
        first.put("Amount", 10.0);

        Map<String, Double> second = new LinkedHashMap<>();
        second.put("Amount", 10.0);
        second.put("V1", 1.5);
        second.put("V2", -0.25);

        String hashA = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", first);
        String hashB = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", second);
        assertThat(hashA).isEqualTo(hashB);
    }

    @Test
    void singleFieldMutationChangesHash() {
        Map<String, Double> features = Map.of("V1", 0.5, "V2", -0.5);
        String base = RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", features);

        assertThat(RequestFingerprint.sha256(2L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", features)).isNotEqualTo(base);
        assertThat(RequestFingerprint.sha256(1L, "Other", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", features)).isNotEqualTo(base);
        assertThat(RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.01"),
                "INR", "IN", "dev-1", features)).isNotEqualTo(base);
        assertThat(RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "USD", "IN", "dev-1", features)).isNotEqualTo(base);
        assertThat(RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "US", "dev-1", features)).isNotEqualTo(base);
        assertThat(RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-2", features)).isNotEqualTo(base);
        assertThat(RequestFingerprint.sha256(1L, "Acme", new BigDecimal("10.00"),
                "INR", "IN", "dev-1", Map.of("V1", 0.6, "V2", -0.5))).isNotEqualTo(base);
    }
}
