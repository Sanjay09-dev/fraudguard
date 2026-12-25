package com.fraudguard.backend.transaction;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

    interface DecisionCount {
        Decision getDecision();
        Long getTotal();
    }

    interface AlertDecisionCount {
        String getDecision();
        Long getTotal();
    }

    interface DailyCount {
        String getDay();
        String getDecision();
        Long getTotal();
    }

    Optional<Transaction> findByIdempotencyKey(String idempotencyKey);
    List<Transaction> findByAccountIdOrderByCreatedAtDesc(Long accountId, Pageable pageable);
    List<Transaction> findByDecisionOrderByCreatedAtDesc(Decision decision, Pageable pageable);
    List<Transaction> findByAccountIdAndDecisionOrderByCreatedAtDesc(Long accountId, Decision decision, Pageable pageable);
    long countByAccountIdAndCreatedAtAfter(Long accountId, Instant since);
    boolean existsByAccountId(Long accountId);
    boolean existsByAccountIdAndDeviceId(Long accountId, String deviceId);

    @Query("select t.decision as decision, count(t) as total from Transaction t group by t.decision")
    List<DecisionCount> decisionCounts();

    @Query("""
            select t.decision as decision, count(t) as total
            from Transaction t
            where t.createdAt >= :from and t.createdAt < :to
            group by t.decision
            """)
    List<DecisionCount> decisionCountsBetween(@Param("from") Instant from, @Param("to") Instant to);

    @Query(value = """
            SELECT t.decision AS decision, count(*) AS total
            FROM alerts a
            JOIN transactions t ON t.id = a.transaction_id
            WHERE a.status = 'OPEN'
            GROUP BY t.decision
            """, nativeQuery = true)
    List<AlertDecisionCount> openAlertDecisionCounts();

    @Query(value = """
            SELECT to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') AS day,
                   decision AS decision,
                   count(*) AS total
            FROM transactions
            WHERE created_at >= :since
            GROUP BY 1, 2
            ORDER BY 1
            """, nativeQuery = true)
    List<DailyCount> dailyCounts(@Param("since") Instant since);

    @Query(value = """
            SELECT to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') AS day,
                   decision AS decision,
                   count(*) AS total
            FROM transactions
            WHERE created_at >= :from AND created_at < :to
            GROUP BY 1, 2
            ORDER BY 1
            """, nativeQuery = true)
    List<DailyCount> dailyCountsBetween(@Param("from") Instant from, @Param("to") Instant to);
}