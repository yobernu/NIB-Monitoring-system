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
    List<ServerNode> findAllByOrderByCreatedAtAsc();
    long countByStatus(String status);

    /**
     * Atomic per-chunk counter increment (no read-modify-write, so concurrent writers cannot lose updates).
     * A CRITICAL line marks the node DEGRADED; unknown node names update nothing.
     */
    @Modifying(flushAutomatically = false, clearAutomatically = false)
    @Query("UPDATE ServerNode s SET s.totalLogCount = COALESCE(s.totalLogCount, 0) + :total, "
        + "s.errorLogCount = COALESCE(s.errorLogCount, 0) + :errors, s.lastHeartbeat = :now, s.updatedAt = :now, "
        + "s.status = CASE WHEN :critical = true THEN 'DEGRADED' ELSE s.status END "
        + "WHERE s.name = :name")
    int recordIngestion(@Param("name") String name, @Param("total") long total, @Param("errors") long errors,
                        @Param("critical") boolean critical, @Param("now") LocalDateTime now);

    /** Periodic reconciliation of the stored counters with the rows actually kept (after retention purges). */
    @Modifying
    @Query("UPDATE ServerNode s SET s.totalLogCount = :total, s.errorLogCount = :errors WHERE s.name = :name")
    int setCounters(@Param("name") String name, @Param("total") long total, @Param("errors") long errors);
}
