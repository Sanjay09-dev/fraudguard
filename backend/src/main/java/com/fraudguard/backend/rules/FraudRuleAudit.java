package com.fraudguard.backend.rules;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "fraud_rule_audit")
public class FraudRuleAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_code", nullable = false, length = 40)
    private String ruleCode;

    @Column(name = "changed_by", nullable = false, length = 50)
    private String changedBy;

    @Column(nullable = false, columnDefinition = "text")
    private String details;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt = Instant.now();

    protected FraudRuleAudit() {}

    public FraudRuleAudit(String ruleCode, String changedBy, String details) {
        this.ruleCode = ruleCode;
        this.changedBy = changedBy;
        this.details = details;
    }

    public Long getId() { return id; }
    public String getRuleCode() { return ruleCode; }
    public String getChangedBy() { return changedBy; }
    public String getDetails() { return details; }
    public Instant getChangedAt() { return changedAt; }
}
