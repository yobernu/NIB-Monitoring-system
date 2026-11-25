package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface IngestionJobRepository extends JpaRepository<IngestionJob, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<IngestionJob> {

    Optional<IngestionJob> findFirstByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(
        String checksumSha256, String serverName, Collection<Status> statuses);

    long countBySourceAndStatusIn(Source source, Collection<Status> statuses);

    List<IngestionJob> findBySourceAndStatusInOrderByIdAsc(Source source, Collection<Status> statuses);

    Page<IngestionJob> findAllByOrderByIdDesc(Pageable pageable);

    Page<IngestionJob> findByStatusOrderByIdDesc(Status status, Pageable pageable);

    /** Resume point + counters, committed in the same transaction as the chunk they describe. */
    @Modifying
    @Query("UPDATE IngestionJob j SET j.linesRead = :linesRead, j.processedBytes = :processedBytes, "
        + "j.ingestedCount = j.ingestedCount + :ingested, j.filteredCount = j.filteredCount + :filtered, "
        + "j.skippedCount = j.skippedCount + :skipped, j.redactedCount = j.redactedCount + :redacted, "
        + "j.futureDatedCount = j.futureDatedCount + :futureDated, "
        + "j.historicalErrorCount = j.historicalErrorCount + :historicalErrors, j.updatedAt = :now WHERE j.id = :id")
    int recordProgress(@Param("id") Long id, @Param("linesRead") long linesRead, @Param("processedBytes") long processedBytes,
                       @Param("ingested") long ingested, @Param("filtered") long filtered, @Param("skipped") long skipped,
                       @Param("redacted") long redacted, @Param("futureDated") long futureDated,
                       @Param("historicalErrors") long historicalErrors, @Param("now") LocalDateTime now);

    // ------------------------------------------------------------------ dispatcher (the database is the queue)

    /** QUEUED jobs and RETRYING jobs whose back-off has elapsed, oldest first. */
    @Query("SELECT j FROM IngestionJob j WHERE j.status = com.nibbank.monitor.entity.IngestionJob.Status.QUEUED "
        + "OR (j.status = com.nibbank.monitor.entity.IngestionJob.Status.RETRYING AND j.nextRetryAt <= :now) ORDER BY j.id")
    List<IngestionJob> findDispatchable(@Param("now") LocalDateTime now, Pageable page);

    List<IngestionJob> findByStatusOrderByIdAsc(Status status);

    long countByStatus(Status status);

    /** Conditional hand-over to a worker: only one dispatcher pass can win a job. */
    @Modifying
    @Query("UPDATE IngestionJob j SET j.status = com.nibbank.monitor.entity.IngestionJob.Status.RUNNING, "
        + "j.startedAt = COALESCE(j.startedAt, :now), j.updatedAt = :now WHERE j.id = :id AND j.status = :expected")
    int markRunning(@Param("id") Long id, @Param("expected") Status expected, @Param("now") LocalDateTime now);

    /** A RUNNING job no worker of this instance is executing (crash, restart, lost status write) goes back to the queue. */
    @Modifying
    @Query("UPDATE IngestionJob j SET j.status = com.nibbank.monitor.entity.IngestionJob.Status.QUEUED, j.updatedAt = :now "
        + "WHERE j.id = :id AND j.status = com.nibbank.monitor.entity.IngestionJob.Status.RUNNING AND j.updatedAt < :staleBefore")
    int requeueRunning(@Param("id") Long id, @Param("staleBefore") LocalDateTime staleBefore, @Param("now") LocalDateTime now);

    /** Same content for the same node in any of the given states (the newest first). */
    List<IngestionJob> findByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(String checksumSha256, String serverName,
                                                                               Collection<Status> statuses);

    Optional<IngestionJob> findFirstBySpoolPathAndStatusIn(String spoolPath, Collection<Status> statuses);

    /** Recent jobs of a node with a committed prefix fingerprint (append-detection candidates). */
    List<IngestionJob> findTop50ByServerNameAndStatusInAndPrefixLengthGreaterThanOrderByIdDesc(String serverName,
                                                                                            Collection<Status> statuses, long minPrefix);

    boolean existsByExtendsJobId(Long extendsJobId);

    boolean existsByRetryOfJobId(Long retryOfJobId);

    /** [serverName, status, count] of jobs in the given states (pending work per node). */
    @Query("SELECT j.serverName, j.status, COUNT(j) FROM IngestionJob j WHERE j.status IN :statuses GROUP BY j.serverName, j.status")
    List<Object[]> countByNodeAndStatus(@Param("statuses") Collection<Status> statuses);

    /** [serverName, status, count] of jobs finished since {@code since}. */
    @Query("SELECT j.serverName, j.status, COUNT(j) FROM IngestionJob j WHERE j.finishedAt >= :since AND j.status IN :statuses "
        + "GROUP BY j.serverName, j.status")
    List<Object[]> countFinishedByNodeAndStatus(@Param("since") LocalDateTime since, @Param("statuses") Collection<Status> statuses);

    /** Archived watcher files whose retention period is over. */
    List<IngestionJob> findTop500ByStatusInAndArchivePathIsNotNullAndFinishedAtBeforeOrderByIdAsc(Collection<Status> statuses,
                                                                                                  LocalDateTime before);

    /** Finished jobs older than the cutoff whose files are gone (archives purged, uploads deleted). */
    @Modifying
    @Query("DELETE FROM IngestionJob j WHERE j.finishedAt < :cutoff AND j.status IN :statuses AND j.archivePath IS NULL")
    int deleteFinishedWithoutFileBefore(@Param("cutoff") LocalDateTime cutoff, @Param("statuses") Collection<Status> statuses);
}
