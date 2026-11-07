package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.PiiAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Append-only access to the PII audit ledger (FR-4.4).
 * Deliberately extends {@link Repository} (not JpaRepository) so that no update or delete
 * operation is exposed to application code. The entity is also {@code @Immutable}, and on MySQL
 * the table is protected by BEFORE UPDATE / BEFORE DELETE triggers (see DataInitializer).
 */
@org.springframework.stereotype.Repository
public interface PiiAuditLogRepository extends Repository<PiiAuditLog, Long> {
    PiiAuditLog save(PiiAuditLog auditLog);
    Optional<PiiAuditLog> findById(Long id);
    long count();
    Page<PiiAuditLog> findAllByOrderByTimestampDesc(Pageable pageable);
    List<PiiAuditLog> findByOperatorUsernameOrderByTimestampDesc(String operatorUsername);
    long countByOperatorUsername(String operatorUsername);

    /** Read-only filtered view of the ledger (all filters optional). */
    @org.springframework.data.jpa.repository.Query(
        "SELECT a FROM PiiAuditLog a WHERE (:operator IS NULL OR LOWER(a.operatorUsername) = :operator) "
        + "AND (:recordId IS NULL OR a.recordId = :recordId) "
        + "AND (:fromTs IS NULL OR a.timestamp >= :fromTs) AND (:toTs IS NULL OR a.timestamp < :toTs) "
        + "ORDER BY a.timestamp DESC, a.id DESC")
    Page<PiiAuditLog> search(@org.springframework.data.repository.query.Param("operator") String operator,
                             @org.springframework.data.repository.query.Param("recordId") Long recordId,
                             @org.springframework.data.repository.query.Param("fromTs") java.time.LocalDateTime fromTs,
                             @org.springframework.data.repository.query.Param("toTs") java.time.LocalDateTime toTs,
                             Pageable pageable);
}
