package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface LogEntryRepository extends JpaRepository<LogEntry, Long>, JpaSpecificationExecutor<LogEntry> {

    List<LogEntry> findByTransactionIdOrderByTimestampAsc(String transactionId);

    Page<LogEntry> findByServerNameOrderByTimestampDesc(String serverName, Pageable pageable);

    Page<LogEntry> findByLogLevelOrderByTimestampDesc(LogLevel logLevel, Pageable pageable);

    Page<LogEntry> findByIsOnlineOrderByTimestampDesc(Boolean isOnline, Pageable pageable);

    long countByLogLevel(LogLevel logLevel);

    long countByServerName(String serverName);

    long countByIsOnline(Boolean isOnline);

    @Query("SELECT COUNT(l) FROM LogEntry l WHERE l.timestamp >= :since")
    long countSince(@Param("since") LocalDateTime since);

    @Query("SELECT l.serverName, COUNT(l) FROM LogEntry l GROUP BY l.serverName")
    List<Object[]> countLogsGroupedByServer();

    @Query("SELECT l.logLevel, COUNT(l) FROM LogEntry l GROUP BY l.logLevel")
    List<Object[]> countLogsGroupedByLevel();

    List<LogEntry> findTop5ByLogLevelInOrderByTimestampDesc(List<LogLevel> logLevels);
}
