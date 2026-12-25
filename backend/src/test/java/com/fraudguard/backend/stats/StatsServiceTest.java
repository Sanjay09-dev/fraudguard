package com.fraudguard.backend.stats;

import com.fraudguard.backend.alert.AlertRepository;
import com.fraudguard.backend.alert.AlertStatus;
import com.fraudguard.backend.transaction.Decision;
import com.fraudguard.backend.transaction.TransactionRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StatsServiceTest {

    private static TransactionRepository.DecisionCount decisionCount(Decision decision, long total) {
        return new TransactionRepository.DecisionCount() {
            @Override public Decision getDecision() { return decision; }
            @Override public Long getTotal() { return total; }
        };
    }

    private static TransactionRepository.AlertDecisionCount openAlertCount(String decision, long total) {
        return new TransactionRepository.AlertDecisionCount() {
            @Override public String getDecision() { return decision; }
            @Override public Long getTotal() { return total; }
        };
    }

    private static TransactionRepository.DailyCount dailyCount(String day, String decision, long total) {
        return new TransactionRepository.DailyCount() {
            @Override public String getDay() { return day; }
            @Override public String getDecision() { return decision; }
            @Override public Long getTotal() { return total; }
        };
    }

    private static AlertRepository.StatusCount statusCount(AlertStatus status, long total) {
        return new AlertRepository.StatusCount() {
            @Override public AlertStatus getStatus() { return status; }
            @Override public Long getTotal() { return total; }
        };
    }

    @Test
    void computeWithWindowFillsZeroActivityUtcDatesAndTotals() {
        TransactionRepository txns = mock(TransactionRepository.class);
        AlertRepository alerts = mock(AlertRepository.class);

        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-04T00:00:00Z");

        when(txns.decisionCountsBetween(from, to)).thenReturn(List.of(
                decisionCount(Decision.APPROVE, 4),
                decisionCount(Decision.REVIEW, 2),
                decisionCount(Decision.BLOCK, 1)
        ));
        when(txns.dailyCountsBetween(from, to)).thenReturn(List.of(
                dailyCount("2026-12-01", "APPROVE", 4),
                dailyCount("2026-12-03", "REVIEW", 2),
                dailyCount("2026-12-03", "BLOCK", 1)
        ));
        when(alerts.statusCounts()).thenReturn(List.of(
                statusCount(AlertStatus.OPEN, 3),
                statusCount(AlertStatus.CONFIRMED_FRAUD, 1)
        ));
        when(txns.openAlertDecisionCounts()).thenReturn(List.of(
                openAlertCount("REVIEW", 2),
                openAlertCount("BLOCK", 1)
        ));

        StatsService.Stats stats = new StatsService(txns, alerts).compute(from, to);

        assertThat(stats.totalTransactions()).isEqualTo(7);
        assertThat(stats.openAlerts()).isEqualTo(3);
        assertThat(stats.decisions())
                .containsEntry("APPROVE", 4L)
                .containsEntry("REVIEW", 2L)
                .containsEntry("BLOCK", 1L);
        assertThat(stats.openAlertsByDecision())
                .containsEntry("APPROVE", 0L)
                .containsEntry("REVIEW", 2L)
                .containsEntry("BLOCK", 1L);
        assertThat(stats.daily()).containsExactly(
                new StatsService.DailyPoint("2026-12-01", 4, 0, 0),
                new StatsService.DailyPoint("2026-12-02", 0, 0, 0),
                new StatsService.DailyPoint("2026-12-03", 0, 2, 1)
        );
    }

    @Test
    void defaultComputeReturnsSevenUtcDaysAndIgnoresOutOfRangeRows() {
        TransactionRepository txns = mock(TransactionRepository.class);
        AlertRepository alerts = mock(AlertRepository.class);

        when(txns.decisionCounts()).thenReturn(List.of());
        when(txns.dailyCounts(any(Instant.class))).thenReturn(List.of(
                dailyCount("1999-01-01", "APPROVE", 99)
        ));
        when(alerts.statusCounts()).thenReturn(List.of());
        when(txns.openAlertDecisionCounts()).thenReturn(List.of());

        StatsService.Stats stats = new StatsService(txns, alerts).compute();

        assertThat(stats.daily()).hasSize(7);
        assertThat(stats.totalTransactions()).isZero();
        assertThat(stats.openAlerts()).isZero();
    }
}
