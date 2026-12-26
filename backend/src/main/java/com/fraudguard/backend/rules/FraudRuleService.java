package com.fraudguard.backend.rules;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class FraudRuleService {

    private final FraudRuleRepository rules;
    private final FraudRuleAuditRepository audit;
    private volatile Map<String, FraudRuleConfig> cache = Map.of();

    public FraudRuleService(FraudRuleRepository rules, FraudRuleAuditRepository audit) {
        this.rules = rules;
        this.audit = audit;
    }

    public List<FraudRuleConfig> listAll() {
        List<FraudRuleConfig> all = rules.findAllByOrderByCodeAsc();
        refreshCache(all);
        return all;
    }

    public List<FraudRuleAudit> recentAudit() {
        return audit.findTop20ByOrderByChangedAtDesc();
    }

    public Optional<FraudRuleConfig> findCached(String code) {
        Map<String, FraudRuleConfig> snapshot = cache;
        if (snapshot.isEmpty()) {
            snapshot = refreshCache(rules.findAllByOrderByCodeAsc());
        }
        return Optional.ofNullable(snapshot.get(code));
    }

    @Transactional
    public FraudRuleConfig update(String code, boolean enabled, BigDecimal weight,
                                  BigDecimal thresholdValue, String changedBy) {
        FraudRuleConfig existing = rules.findById(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown rule: " + code));

        if (weight == null || weight.compareTo(BigDecimal.ZERO) < 0 || weight.compareTo(BigDecimal.ONE) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Weight must be between 0 and 1");
        }
        BigDecimal normalizedWeight = weight.setScale(4, RoundingMode.HALF_UP);

        BigDecimal normalizedThreshold = null;
        if ("HIGH_AMOUNT".equals(code) || "VELOCITY".equals(code)) {
            if (thresholdValue == null || thresholdValue.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Threshold must be greater than 0 for " + code);
            }
            normalizedThreshold = thresholdValue.setScale(2, RoundingMode.HALF_UP);
        }

        String before = "enabled=" + existing.isEnabled()
                + ", weight=" + existing.getWeight()
                + ", threshold=" + existing.getThresholdValue();
        String after = "enabled=" + enabled
                + ", weight=" + normalizedWeight
                + ", threshold=" + normalizedThreshold;

        existing.apply(enabled, normalizedWeight, normalizedThreshold, changedBy, Instant.now());
        FraudRuleConfig saved = rules.save(existing);
        audit.save(new FraudRuleAudit(code, changedBy, before + " -> " + after));
        refreshCache(rules.findAllByOrderByCodeAsc());
        return saved;
    }

    private Map<String, FraudRuleConfig> refreshCache(List<FraudRuleConfig> all) {
        Map<String, FraudRuleConfig> next = new LinkedHashMap<>();
        for (FraudRuleConfig cfg : all) {
            next.put(cfg.getCode(), cfg);
        }
        cache = Map.copyOf(next);
        return cache;
    }
}
