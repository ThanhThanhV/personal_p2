package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WmsTaskDetailRepo extends BaseRepo<WmsTaskDetail, Long> {

    Optional<WmsTaskDetail> findByCompanyIdAndId(Long cid, Long id);

    List<WmsTaskDetail> findByCompanyIdAndTaskId(Long cid, Long taskId);

    @Query("""
            SELECT d
            FROM WmsTaskDetail d
            JOIN WmsTask t ON t.id = d.taskId
            WHERE t.companyId = :companyId
              AND t.status IN (1, 2)
              AND (:excludeTaskId IS NULL OR t.id <> :excludeTaskId)
              AND (
                  (:refLineId IS NOT NULL AND d.refLineId = :refLineId)
                  OR (:refHeaderCode IS NOT NULL AND (d.refHeaderCode = :refHeaderCode OR d.refCode = :refHeaderCode OR t.refCode = :refHeaderCode) AND d.itemId = :itemId)
              )
            """)
    List<WmsTaskDetail> findActiveTaskDetailsByRefLine(
            @Param("companyId") Long companyId,
            @Param("refLineId") Long refLineId,
            @Param("refHeaderCode") String refHeaderCode,
            @Param("itemId") Long itemId,
            @Param("excludeTaskId") Long excludeTaskId
    );

}
