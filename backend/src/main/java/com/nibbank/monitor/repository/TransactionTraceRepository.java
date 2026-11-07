package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.TransactionTrace;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionTraceRepository extends JpaRepository<TransactionTrace, Long>, JpaSpecificationExecutor<TransactionTrace> {

    Optional<TransactionTrace> findByTransactionId(String transactionId);

    Page<TransactionTrace> findAllByOrderByStartTimeDesc(Pageable pageable);

    Page<TransactionTrace> findByStatusOrderByStartTimeDesc(String status, Pageable pageable);

    long countByStatus(String status);

    @Query("SELECT AVG(t.totalLatencyMs) FROM TransactionTrace t WHERE t.totalLatencyMs IS NOT NULL AND t.startTime >= :since")
    Double getAverageLatencySince(@Param("since") LocalDateTime since);

    List<TransactionTrace> findByTotalLatencyMsGreaterThanAndStartTimeGreaterThanEqual(Long latencyMs, LocalDateTime since);

    /** [year, month, day, hour, status, count, latencySum, latencyCount] for traces started at or after {@code since}. */
    @Query("SELECT YEAR(t.startTime), MONTH(t.startTime), DAY(t.startTime), HOUR(t.startTime), t.status, COUNT(t), "
        + "SUM(t.totalLatencyMs), COUNT(t.totalLatencyMs) "
        + "FROM TransactionTrace t WHERE t.startTime >= :since "
        + "GROUP BY YEAR(t.startTime), MONTH(t.startTime), DAY(t.startTime), HOUR(t.startTime), t.status")
    List<Object[]> countByHourAndStatusSince(@Param("since") LocalDateTime since);
}
