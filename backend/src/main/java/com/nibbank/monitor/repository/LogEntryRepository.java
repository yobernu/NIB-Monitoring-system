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
public interface LogEntryRepository extends JpaRepository<LogEntry, Long>, JpaSpecificationExecutor<LogEntry>, LogEntryRepositoryCustom {

    List<LogEntry> findByTransactionIdOrderByTimestampAsc(String transactionId);

    Page<LogEntry> findByServerNameOrderByTimestampDesc(String serverName, Pageable pageable);

    Page<LogEntry> findByLogLevelOrderByTimestampDesc(LogLevel logLevel, Pageable pageable);

    Page<LogEntry> findByIsOnlineOrderByTimestampDesc(Boolean isOnline, Pageable pageable);

    long countByLogLevel(LogLevel logLevel);

    long countByServerName(String serverName);

    boolean existsByServerName(String serverName);

    long countByIsOnline(Boolean isOnline);

    @Query("SELECT COUNT(l) FROM LogEntry l WHERE l.timestamp >= :since")
    long countSince(@Param("since") LocalDateTime since);

    @Query("SELECT l.serverName, COUNT(l) FROM LogEntry l GROUP BY l.serverName")
    List<Object[]> countLogsGroupedByServer();

    @Query("SELECT l.logLevel, COUNT(l) FROM LogEntry l GROUP BY l.logLevel")
    List<Object[]> countLogsGroupedByLevel();

    /** [level, isOnline, count]: all dashboard log counters from one covering-index scan. */
    @Query("SELECT l.logLevel, l.isOnline, COUNT(l) FROM LogEntry l GROUP BY l.logLevel, l.isOnline")
    List<Object[]> countGroupedByLevelAndOnline();

    /** [serverName, total, errors] for counter reconciliation. */
    @Query("SELECT l.serverName, COUNT(l), SUM(CASE WHEN l.logLevel IN (com.nibbank.monitor.entity.LogLevel.ERROR, "
        + "com.nibbank.monitor.entity.LogLevel.CRITICAL) THEN 1 ELSE 0 END) FROM LogEntry l GROUP BY l.serverName")
    List<Object[]> countTotalsAndErrorsByServer();

    List<LogEntry> findTop5ByLogLevelInOrderByTimestampDesc(List<LogLevel> logLevels);

    List<LogEntry> findTop5ByServerNameAndLogLevelInOrderByTimestampDesc(String serverName, List<LogLevel> logLevels);

    /** [serverName, count] of lines with one of {@code levels} at or after {@code since} (alert burst rule). */
    @Query("SELECT l.serverName, COUNT(l) FROM LogEntry l WHERE l.timestamp >= :since AND l.logLevel IN :levels GROUP BY l.serverName")
    List<Object[]> countByServerSince(@Param("since") LocalDateTime since, @Param("levels") List<LogLevel> levels);

    @Query("SELECT MAX(l.timestamp) FROM LogEntry l WHERE l.serverName = :serverName")
    LocalDateTime findLatestTimestampForServer(@Param("serverName") String serverName);

    /** [year, month, day, hour, level, count] for lines at or after {@code since} (dashboard trend chart). */
    @Query("SELECT YEAR(l.timestamp), MONTH(l.timestamp), DAY(l.timestamp), HOUR(l.timestamp), l.logLevel, COUNT(l) "
        + "FROM LogEntry l WHERE l.timestamp >= :since "
        + "GROUP BY YEAR(l.timestamp), MONTH(l.timestamp), DAY(l.timestamp), HOUR(l.timestamp), l.logLevel")
    List<Object[]> countByHourAndLevelSince(@Param("since") LocalDateTime since);
}
