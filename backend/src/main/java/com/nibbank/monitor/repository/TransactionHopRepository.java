package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TransactionHopRepository extends JpaRepository<TransactionHop, Long> {
    List<TransactionHop> findByTraceOrderByHopOrderAsc(TransactionTrace trace);
    List<TransactionHop> findByServerName(String serverName);
}
