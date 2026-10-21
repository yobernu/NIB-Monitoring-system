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
import java.util.Optional;

@Repository
public interface TransactionTraceRepository extends JpaRepository<TransactionTrace, Long>, JpaSpecificationExecutor<TransactionTrace> {

    Optional<TransactionTrace> findByTransactionId(String transactionId);

    Page<TransactionTrace> findAllByOrderByStartTimeDesc(Pageable pageable);

    Page<TransactionTrace> findByStatusOrderByStartTimeDesc(String status, Pageable pageable);

    long countByStatus(String status);

    @Query("SELECT AVG(t.totalLatencyMs) FROM TransactionTrace t WHERE t.totalLatencyMs IS NOT NULL AND t.startTime >= :since")
    Double getAverageLatencySince(@Param("since") LocalDateTime since);
}
