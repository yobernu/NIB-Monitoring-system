package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.ServerNode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ServerNodeRepository extends JpaRepository<ServerNode, Long> {
    Optional<ServerNode> findByName(String name);

    /**
     * Row lock on a node: ingestion decisions for one node (duplicate / new) are serialised across uploads, the
     * watcher and any other thread, so the same file is never accepted twice.
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM ServerNode s WHERE s.name = :name")
    Optional<ServerNode> lockByName(@Param("name") String name);
    List<ServerNode> findAllByOrderByCreatedAtAsc();
    long countByStatus(String status);

    /**
     * Atomic per-chunk counter increment (no read-modify-write, so concurrent writers cannot lose updates; unknown
     * node names update nothing) and heartbeat. A live CRITICAL entry degrades the node only from ONLINE (a status set
     * by an operator — DEGRADED or OFFLINE — is never overridden) and marks the change as AUTO, so it can recover
     * by itself. {@code statusSource} is assigned before {@code status}: MySQL evaluates SET items left to right.
     */
    @Modifying(flushAutomatically = false, clearAutomatically = false)
    @Query("UPDATE ServerNode s SET s.totalLogCount = COALESCE(s.totalLogCount, 0) + :total, "
        + "s.errorLogCount = COALESCE(s.errorLogCount, 0) + :errors, s.lastHeartbeat = :now, s.updatedAt = :now, "
        + "s.lastLiveCriticalAt = CASE WHEN :liveCritical = true THEN :now ELSE s.lastLiveCriticalAt END, "
        + "s.statusSource = CASE WHEN :liveCritical = true AND s.status = 'ONLINE' THEN 'AUTO' ELSE s.statusSource END, "
        + "s.status = CASE WHEN :liveCritical = true AND s.status = 'ONLINE' THEN 'DEGRADED' ELSE s.status END "
        + "WHERE s.name = :name")
    int recordIngestion(@Param("name") String name, @Param("total") long total, @Param("errors") long errors,
                        @Param("liveCritical") boolean liveCritical, @Param("now") LocalDateTime now);

    /** Nodes degraded automatically return to ONLINE after a quiet period without live CRITICAL entries. */
    @Modifying
    @Query("UPDATE ServerNode s SET s.status = 'ONLINE', s.updatedAt = :now WHERE s.status = 'DEGRADED' "
        + "AND s.statusSource = 'AUTO' AND (s.lastLiveCriticalAt IS NULL OR s.lastLiveCriticalAt < :quietSince)")
    int recoverAutoDegraded(@Param("quietSince") LocalDateTime quietSince, @Param("now") LocalDateTime now);

    /** A delivery for the node reached a watch folder (feeds the per-node silence rule). */
    @Modifying
    @Query("UPDATE ServerNode s SET s.lastFileReceivedAt = :now WHERE s.name = :name")
    int markFileReceived(@Param("name") String name, @Param("now") LocalDateTime now);

    /** Periodic reconciliation of the stored counters with the rows actually kept (after retention purges). */
    @Modifying
    @Query("UPDATE ServerNode s SET s.totalLogCount = :total, s.errorLogCount = :errors WHERE s.name = :name")
    int setCounters(@Param("name") String name, @Param("total") long total, @Param("errors") long errors);
}
