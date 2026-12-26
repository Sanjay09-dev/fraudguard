package com.fraudguard.backend.rules;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "fraud_rules")
public class FraudRuleConfig {

    @Id
    @Column(length = 40)
    private String code;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false, precision = 5, scale = 4)
    private BigDecimal weight;

    @Column(name = "threshold_value", precision = 14, scale = 2)
    private BigDecimal thresholdValue;

    @Column(nullable = false, length = 200)
    private String description;

    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FraudRuleConfig() {}

    public FraudRuleConfig(String code, boolean enabled, BigDecimal weight,
                           BigDecimal thresholdValue, String description,
                           String updatedBy, Instant updatedAt) {
        this.code = code;
        this.enabled = enabled;
        this.weight = weight;
        this.thresholdValue = thresholdValue;
        this.description = description;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
    }

    public String getCode() { return code; }
    public boolean isEnabled() { return enabled; }
    public BigDecimal getWeight() { return weight; }
    public BigDecimal getThresholdValue() { return thresholdValue; }
    public String getDescription() { return description; }
    public String getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void apply(boolean enabled, BigDecimal weight, BigDecimal thresholdValue,
                      String updatedBy, Instant updatedAt) {
        this.enabled = enabled;
        this.weight = weight;
        this.thresholdValue = thresholdValue;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
    }
}
