package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface WmsTaskLineRepo extends BaseRepo<WmsTaskLine, Long> {

    Optional<WmsTaskLine> findByCompanyIdAndId(Long cid, Long id);

    List<WmsTaskLine> findByCompanyIdAndTaskId(Long cid, Long taskId);

    List<WmsTaskLine> findByCompanyIdAndTaskIdIn(Long cid, Collection<Long> taskIds);

    List<WmsTaskLine> findByCompanyIdAndRefIdIn(Long cid, Collection<Long> refIds);

    List<WmsTaskLine> findByCompanyIdAndRefHeaderCode(Long cid, String refHeaderCode);

    List<WmsTaskLine> findByCompanyIdAndRefHeaderCodeIn(Long cid, Collection<String> refHeaderCodes);

    @Query("""
            SELECT d
            FROM WmsTaskLine d
            JOIN WmsTask t ON t.id = d.taskId
            WHERE t.companyId = :companyId
              AND t.status IN (1, 2)
              AND (:excludeTaskId IS NULL OR t.id <> :excludeTaskId)
              AND (
                  (:refId IS NOT NULL AND d.refId = :refId)
                  OR (:refHeaderCode IS NOT NULL AND d.refHeaderCode = :refHeaderCode AND d.itemId = :itemId)
              )
            """)
    List<WmsTaskLine> findActiveTaskLinesByRefId(
            @Param("companyId") Long companyId,
            @Param("refId") Long refId,
            @Param("refHeaderCode") String refHeaderCode,
            @Param("itemId") Long itemId,
            @Param("excludeTaskId") Long excludeTaskId
    );

}
