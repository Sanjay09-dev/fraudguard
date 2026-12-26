package com.fraudguard.backend.rules;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudRuleRepository extends JpaRepository<FraudRuleConfig, String> {
    List<FraudRuleConfig> findAllByOrderByCodeAsc();
}
