package com.fraudguard.backend.rules;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

@Component
public class HighAmountRule implements FraudRule {

    private final BigDecimal defaultThreshold;
    private final FraudRuleService ruleService;

    @Autowired
    public HighAmountRule(@Value("${fraud.high-amount-threshold}") BigDecimal threshold,
                          @Autowired(required = false) FraudRuleService ruleService) {
        this.defaultThreshold = threshold;
        this.ruleService = ruleService;
    }

    public HighAmountRule(BigDecimal threshold) {
        this(threshold, null);
    }

    @Override
    public Optional<RuleHit> evaluate(RuleContext ctx) {
        BigDecimal threshold = defaultThreshold;
        if (ruleService != null) {
            Optional<FraudRuleConfig> cfg = ruleService.findCached("HIGH_AMOUNT");
            if (cfg.isPresent() && cfg.get().getThresholdValue() != null) {
                threshold = cfg.get().getThresholdValue();
            }
        }
        if (ctx.amount().compareTo(threshold) >= 0) {
            return Optional.of(new RuleHit("HIGH_AMOUNT", new BigDecimal("0.50"),
                    "amount " + ctx.amount() + " >= limit " + threshold));
        }
        return Optional.empty();
    }
}
