package com.xdp.inv.job.repo;

import com.xdp.inv.job.model.JobExecutionLog;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Collection;

@Repository
public interface JobExecutionLogRepo extends BaseRepo<JobExecutionLog, Long> {

    @Query("""
                SELECT l
                FROM JobExecutionLog l
                WHERE (:cid = 0 OR l.companyId = :cid)
                  AND (:jobCode IS NULL OR l.jobCode = :jobCode)
                  AND (:status IS NULL OR l.status = :status)
                  AND (:fromDate IS NULL OR l.startTime >= :fromDate)
                  AND (:toDate IS NULL OR l.startTime <= :toDate)
                ORDER BY l.startTime DESC
            """)
    Page<JobExecutionLog> search(
            @Param("cid") Long cid,
            @Param("jobCode") String jobCode,
            @Param("status") Integer status,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            Pageable pageable
    );

    @Query("""
            SELECT l FROM JobExecutionLog l
            WHERE (:cid = 0 OR l.companyId = :cid)
              AND (l.attempt = 0 OR (l.manual = false AND l.attempt = (
                    SELECT MAX(detail.attempt) FROM JobExecutionLog detail
                    WHERE detail.executionId = l.executionId
              )))
              AND (:jobCode IS NULL OR l.jobCode = :jobCode)
              AND (:status IS NULL OR l.status = :status)
              AND (:triggerSource IS NULL OR l.triggerSource = :triggerSource)
              AND (:parentExecutionId IS NULL OR l.parentExecutionId = :parentExecutionId)
              AND (:fromDate IS NULL OR l.startTime >= :fromDate)
              AND (:toDate IS NULL OR l.startTime <= :toDate)
            ORDER BY l.startTime DESC
            """)
    Page<JobExecutionLog> searchExecutions(
            @Param("cid") Long cid,
            @Param("jobCode") String jobCode,
            @Param("status") Integer status,
            @Param("triggerSource") String triggerSource,
            @Param("parentExecutionId") String parentExecutionId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            Pageable pageable
    );

    Optional<JobExecutionLog> findFirstByExecutionIdAndAttempt(String executionId, Integer attempt);

    List<JobExecutionLog> findAllByExecutionIdOrderByAttemptAscStartTimeAsc(String executionId);

    List<JobExecutionLog> findAllByParentExecutionIdAndAttemptOrderByStartTimeDesc(
            String parentExecutionId,
            Integer attempt
    );

    @Query("""
            SELECT l FROM JobExecutionLog l
            WHERE l.attempt = 0
              AND l.status IN :statuses
              AND l.startTime < :beforeTime
            ORDER BY l.startTime
            """)
    List<JobExecutionLog> findStaleMasterExecutions(
            @Param("statuses") Collection<Integer> statuses,
            @Param("beforeTime") Instant beforeTime,
            Pageable pageable
    );

    @Modifying
    @Query("""
                DELETE FROM JobExecutionLog l
                WHERE l.jobCode = :jobCode
                  AND l.startTime < :beforeDate
            """)
    int deleteBeforeByJobCode(
            @Param("jobCode") String jobCode,
            @Param("beforeDate") Instant beforeDate
    );

}
