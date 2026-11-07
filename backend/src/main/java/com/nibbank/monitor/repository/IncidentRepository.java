package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.Incident;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface IncidentRepository extends JpaRepository<Incident, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Incident> {
    Page<Incident> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<Incident> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);
    Page<Incident> findByServerNameOrderByCreatedAtDesc(String serverName, Pageable pageable);
    Page<Incident> findBySeverityOrderByCreatedAtDesc(String severity, Pageable pageable);
    long countByStatus(String status);
    long countBySeverity(String severity);
}
