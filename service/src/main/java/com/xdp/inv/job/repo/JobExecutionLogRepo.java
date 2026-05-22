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
