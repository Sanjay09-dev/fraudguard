package com.fraudguard.backend.rules;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FraudRuleServiceTest {

    @Test
    void updatePersistsRuleWritesAuditAndRefreshesCache() {
        FraudRuleRepository repo = mock(FraudRuleRepository.class);
        FraudRuleAuditRepository audit = mock(FraudRuleAuditRepository.class);
        FraudRuleConfig rule = new FraudRuleConfig("HIGH_AMOUNT", true, new BigDecimal("0.5000"),
                new BigDecimal("50000.00"), "High amount", "system", Instant.now());

        when(repo.findById("HIGH_AMOUNT")).thenReturn(Optional.of(rule));
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(repo.findAllByOrderByCodeAsc()).thenReturn(List.of(rule));

        FraudRuleService service = new FraudRuleService(repo, audit);
        FraudRuleConfig updated = service.update("HIGH_AMOUNT", false,
                new BigDecimal("0.40"), new BigDecimal("75000"), "admin-1");

        assertThat(updated.isEnabled()).isFalse();
        assertThat(updated.getWeight()).isEqualByComparingTo("0.4000");
        assertThat(updated.getThresholdValue()).isEqualByComparingTo("75000.00");
        assertThat(service.findCached("HIGH_AMOUNT")).get().extracting(FraudRuleConfig::isEnabled).isEqualTo(false);

        ArgumentCaptor<FraudRuleAudit> auditCaptor = ArgumentCaptor.forClass(FraudRuleAudit.class);
        verify(audit).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getChangedBy()).isEqualTo("admin-1");
        assertThat(auditCaptor.getValue().getDetails()).contains("50000.00", "75000.00", "enabled=false");
    }

    @Test
    void updateRejectsOutOfRangeWeightAndNonPositiveThreshold() {
        FraudRuleRepository repo = mock(FraudRuleRepository.class);
        FraudRuleAuditRepository audit = mock(FraudRuleAuditRepository.class);
        FraudRuleConfig rule = new FraudRuleConfig("HIGH_AMOUNT", true, new BigDecimal("0.5000"),
                new BigDecimal("50000.00"), "High amount", "system", Instant.now());
        when(repo.findById("HIGH_AMOUNT")).thenReturn(Optional.of(rule));

        FraudRuleService service = new FraudRuleService(repo, audit);

        assertThatThrownBy(() -> service.update("HIGH_AMOUNT", true,
                new BigDecimal("1.50"), new BigDecimal("50000"), "admin"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.update("HIGH_AMOUNT", true,
                new BigDecimal("0.50"), BigDecimal.ZERO, "admin"))
                .isInstanceOf(ResponseStatusException.class);
        verify(audit, never()).save(any());
    }
}
