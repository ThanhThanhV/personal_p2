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
                  AND (:filterJobCode = false OR l.jobCode = :jobCode)
                  AND (:filterStatus = false OR l.status = :status)
                  AND l.startTime >= :fromDate
                  AND l.startTime <= :toDate
                ORDER BY l.startTime DESC
            """)
    Page<JobExecutionLog> search(
            @Param("cid") Long cid,
            @Param("filterJobCode") boolean filterJobCode,
            @Param("jobCode") String jobCode,
            @Param("filterStatus") boolean filterStatus,
            @Param("status") Integer status,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            Pageable pageable
    );

    @Query("""
            SELECT l FROM JobExecutionLog l
            WHERE (:cid = 0 OR l.companyId = :cid)
              AND l.attempt = 0
              AND (:filterJobCode = false OR l.jobCode = :jobCode)
              AND (:filterStatus = false OR l.status = :status)
              AND (:filterTriggerSource = false OR l.triggerSource = :triggerSource)
              AND (:filterParentExecutionId = false OR l.parentExecutionId = :parentExecutionId)
              AND l.startTime >= :fromDate
              AND l.startTime <= :toDate
            ORDER BY l.startTime DESC
            """)
    Page<JobExecutionLog> searchExecutions(
            @Param("cid") Long cid,
            @Param("filterJobCode") boolean filterJobCode,
            @Param("jobCode") String jobCode,
            @Param("filterStatus") boolean filterStatus,
            @Param("status") Integer status,
            @Param("filterTriggerSource") boolean filterTriggerSource,
            @Param("triggerSource") String triggerSource,
            @Param("filterParentExecutionId") boolean filterParentExecutionId,
            @Param("parentExecutionId") String parentExecutionId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            Pageable pageable
    );

    @Query("""
            SELECT l FROM JobExecutionLog l
            WHERE (:cid = 0 OR l.companyId = :cid)
              AND l.attempt = 0
              AND (:filterJobCodes = false OR l.jobCode IN :jobCodes)
              AND (:filterStatuses = false OR l.status IN :statuses)
              AND (:filterTriggerSources = false OR l.triggerSource IN :triggerSources)
              AND (:filterParentExecutionId = false OR l.parentExecutionId = :parentExecutionId)
              AND (:filterExecutionId = false OR l.executionId = :executionId)
              AND (:filterRunBy = false OR LOWER(COALESCE(l.runBy, '')) LIKE LOWER(CONCAT('%', :runBy, '%')))
              AND l.startTime >= :fromDate
              AND l.startTime <= :toDate
            ORDER BY l.startTime DESC
            """)
    Page<JobExecutionLog> searchExecutionsByPayload(
            @Param("cid") Long cid,
            @Param("filterJobCodes") boolean filterJobCodes,
            @Param("jobCodes") List<String> jobCodes,
            @Param("filterStatuses") boolean filterStatuses,
            @Param("statuses") List<Integer> statuses,
            @Param("filterTriggerSources") boolean filterTriggerSources,
            @Param("triggerSources") List<String> triggerSources,
            @Param("filterParentExecutionId") boolean filterParentExecutionId,
            @Param("parentExecutionId") String parentExecutionId,
            @Param("filterExecutionId") boolean filterExecutionId,
            @Param("executionId") String executionId,
            @Param("filterRunBy") boolean filterRunBy,
            @Param("runBy") String runBy,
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
