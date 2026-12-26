package com.fraudguard.backend.rules;

import com.fraudguard.backend.transaction.TransactionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

@Component
public class VelocityRule implements FraudRule {

    private final TransactionRepository txns;
    private final int defaultMaxPerMinute;
    private final FraudRuleService ruleService;

    @Autowired
    public VelocityRule(TransactionRepository txns,
                        @Value("${fraud.velocity-max-per-minute}") int maxPerMinute,
                        @Autowired(required = false) FraudRuleService ruleService) {
        this.txns = txns;
        this.defaultMaxPerMinute = maxPerMinute;
        this.ruleService = ruleService;
    }

    public VelocityRule(TransactionRepository txns, int maxPerMinute) {
        this(txns, maxPerMinute, null);
    }

    @Override
    public Optional<RuleHit> evaluate(RuleContext ctx) {
        int maxPerMinute = defaultMaxPerMinute;
        if (ruleService != null) {
            Optional<FraudRuleConfig> cfg = ruleService.findCached("VELOCITY");
            if (cfg.isPresent() && cfg.get().getThresholdValue() != null) {
                maxPerMinute = cfg.get().getThresholdValue().intValue();
            }
        }
        long recent = txns.countByAccountIdAndCreatedAtAfter(
                ctx.account().getId(), ctx.now().minusSeconds(60));
        if (recent >= maxPerMinute) {
            return Optional.of(new RuleHit("VELOCITY", new BigDecimal("0.60"),
                    (recent + 1) + " transactions in the last 60 seconds"));
        }
        return Optional.empty();
    }
}
