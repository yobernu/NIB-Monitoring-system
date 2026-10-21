package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.PiiAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PiiAuditLogRepository extends JpaRepository<PiiAuditLog, Long> {
    Page<PiiAuditLog> findAllByOrderByTimestampDesc(Pageable pageable);
    List<PiiAuditLog> findByOperatorUsernameOrderByTimestampDesc(String operatorUsername);
    long countByOperatorUsername(String operatorUsername);
}
