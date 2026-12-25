package com.fraudguard.backend.stats;

import com.fraudguard.backend.alert.AlertRepository;
import com.fraudguard.backend.alert.AlertStatus;
import com.fraudguard.backend.transaction.Decision;
import com.fraudguard.backend.transaction.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class StatsService {

    public record DailyPoint(String date, long approve, long review, long block) {}

    public record Stats(long totalTransactions, long openAlerts,
                        Map<String, Long> decisions, Map<String, Long> alertStatuses,
                        Map<String, Long> openAlertsByDecision, List<DailyPoint> daily) {}

    private final TransactionRepository txns;
    private final AlertRepository alerts;

    public StatsService(TransactionRepository txns, AlertRepository alerts) {
        this.txns = txns;
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public Stats compute() {
        LocalDate last = LocalDate.now(ZoneOffset.UTC);
        LocalDate first = last.minusDays(6);
        Instant since = first.atStartOfDay().toInstant(ZoneOffset.UTC);
        return summarize(txns.decisionCounts(), txns.dailyCounts(since), first, last);
    }

    @Transactional(readOnly = true)
    public Stats compute(Instant from, Instant to) {
        LocalDate first = from.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate last = to.minusNanos(1).atZone(ZoneOffset.UTC).toLocalDate();
        return summarize(txns.decisionCountsBetween(from, to),
                txns.dailyCountsBetween(from, to), first, last);
    }

    private Stats summarize(List<TransactionRepository.DecisionCount> decisionRows,
                            List<TransactionRepository.DailyCount> dailyRows,
                            LocalDate first, LocalDate last) {
        Map<String, Long> decisions = new LinkedHashMap<>();
        for (Decision decision : Decision.values()) decisions.put(decision.name(), 0L);
        decisionRows.forEach(row -> decisions.put(row.getDecision().name(), row.getTotal()));
        long total = decisions.values().stream().mapToLong(Long::longValue).sum();

        Map<String, Long> statuses = new LinkedHashMap<>();
        for (AlertStatus status : AlertStatus.values()) statuses.put(status.name(), 0L);
        alerts.statusCounts().forEach(row -> statuses.put(row.getStatus().name(), row.getTotal()));

        Map<String, Long> openAlertsByDecision = new LinkedHashMap<>();
        for (Decision decision : Decision.values()) openAlertsByDecision.put(decision.name(), 0L);
        txns.openAlertDecisionCounts().forEach(row ->
                openAlertsByDecision.put(row.getDecision(), row.getTotal()));

        Map<String, long[]> byDay = new LinkedHashMap<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            byDay.put(day.toString(), new long[3]);
        }
        for (var row : dailyRows) {
            long[] slot = byDay.get(row.getDay());
            if (slot == null) continue;
            switch (Decision.valueOf(row.getDecision())) {
                case APPROVE -> slot[0] = row.getTotal();
                case REVIEW -> slot[1] = row.getTotal();
                case BLOCK -> slot[2] = row.getTotal();
            }
        }
        List<DailyPoint> daily = byDay.entrySet().stream()
                .map(entry -> new DailyPoint(entry.getKey(), entry.getValue()[0],
                        entry.getValue()[1], entry.getValue()[2]))
                .toList();

        return new Stats(total, statuses.get(AlertStatus.OPEN.name()), decisions,
                statuses, openAlertsByDecision, daily);
    }
}
