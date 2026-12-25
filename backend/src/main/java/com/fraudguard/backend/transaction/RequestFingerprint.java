package com.fraudguard.backend.transaction;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

public final class RequestFingerprint {

    private RequestFingerprint() {}

    public static String sha256(Long accountId, String merchant, BigDecimal amount,
                                String currency, String country, String deviceId,
                                Map<String, Double> features) {
        StringBuilder canonical = new StringBuilder(128);
        appendField(canonical, accountId == null ? "" : accountId.toString());
        appendField(canonical, merchant == null ? "" : merchant);
        appendField(canonical, normalizeAmount(amount));
        appendField(canonical, currency == null ? "" : currency);
        appendField(canonical, country == null ? "" : country);
        appendField(canonical, deviceId == null ? "" : deviceId);

        if (features != null && !features.isEmpty()) {
            TreeMap<String, Double> sorted = new TreeMap<>(features);
            appendField(canonical, Integer.toString(sorted.size()));
            for (Map.Entry<String, Double> entry : sorted.entrySet()) {
                appendField(canonical, entry.getKey());
                appendField(canonical, normalizeDouble(entry.getValue()));
            }
        } else {
            appendField(canonical, "0");
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    private static void appendField(StringBuilder out, String value) {
        out.append(value.length()).append(':').append(value).append('\n');
    }

    private static String normalizeAmount(BigDecimal amount) {
        if (amount == null) return "";
        if (amount.compareTo(BigDecimal.ZERO) == 0) return "0";
        return amount.stripTrailingZeros().toPlainString();
    }

    private static String normalizeDouble(Double value) {
        if (value == null) return "";
        double v = value == 0.0 ? 0.0 : value;
        return Double.toString(v);
    }
}
