package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AlertEventRepository extends JpaRepository<AlertEvent, Long>, JpaSpecificationExecutor<AlertEvent> {
    Page<AlertEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<AlertEvent> findBySeverityOrderByCreatedAtDesc(AlertSeverity severity, Pageable pageable);
    List<AlertEvent> findByAcknowledgedFalseOrderByCreatedAtDesc();
    long countBySeverity(AlertSeverity severity);
    long countByAcknowledgedFalse();
    boolean existsByRuleKeyAndAcknowledgedFalse(String ruleKey);
    boolean existsByRuleKeyAndCreatedAtAfter(String ruleKey, java.time.LocalDateTime since);
}
