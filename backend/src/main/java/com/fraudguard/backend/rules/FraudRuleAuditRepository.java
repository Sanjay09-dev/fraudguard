package com.fraudguard.backend.rules;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudRuleAuditRepository extends JpaRepository<FraudRuleAudit, Long> {
    List<FraudRuleAudit> findTop20ByOrderByChangedAtDesc();
}
