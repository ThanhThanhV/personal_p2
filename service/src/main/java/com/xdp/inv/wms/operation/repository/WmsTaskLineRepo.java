package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.wms.operation.dto.projection.PutAwayProgressProjection;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsTaskLineRepo extends BaseRepo<WmsTaskLine, Long> {

    Optional<WmsTaskLine> findByCompanyIdAndId(Long cid, Long id);

    List<WmsTaskLine> findAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    List<WmsTaskLine> findByCompanyIdAndTaskId(Long cid, Long taskId);

    Stream<WmsTaskLine> streamAllByCompanyIdAndTaskId(Long cid, Long taskId);

    List<WmsTaskLine> findByCompanyIdAndTaskIdIn(Long cid, Collection<Long> taskIds);

    List<WmsTaskLine> findByCompanyIdAndRefIdIn(Long cid, Collection<Long> refIds);

    Stream<WmsTaskLine> streamAllByCompanyIdAndRefIdIn(
            Long cid,
            Collection<Long> refIds
    );

    List<WmsTaskLine> findByCompanyIdAndRefHeaderCode(Long cid, String refHeaderCode);

    Stream<WmsTaskLine> streamAllByCompanyIdAndRefHeaderCode(Long cid, String refHeaderCode);

    List<WmsTaskLine> findByCompanyIdAndRefHeaderCodeIn(Long cid, Collection<String> refHeaderCodes);

    @Query("""
            SELECT line
            FROM WmsTaskLine line
            JOIN WmsTask task ON task.id = line.taskId
            WHERE line.companyId = :companyId
              AND task.companyId = :companyId
              AND task.taskType = :taskType
              AND task.status NOT IN :excludedTaskStatuses
              AND task.state <> :cancelledState
              AND line.state <> :cancelledState
              AND line.siteId IN :siteIds
              AND line.warehouseId IN :warehouseIds
              AND line.itemId IN :itemIds
            """)
    Stream<WmsTaskLine> streamActivePhysicalPlans(
            @Param("companyId") Long companyId,
            @Param("taskType") String taskType,
            @Param("excludedTaskStatuses") Set<Integer> excludedTaskStatuses,
            @Param("cancelledState") String cancelledState,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT taskLine.refId AS refId,
                   SUM(taskLine.quantity) AS quantity
            FROM WmsTaskLine taskLine
            JOIN WmsTask task ON task.id = taskLine.taskId
            WHERE task.companyId = :companyId
              AND task.taskType = :taskType
              AND task.status NOT IN :excludedTaskStatuses
              AND taskLine.refId IN :refIds
              AND taskLine.state <> :cancelledLineState
            GROUP BY taskLine.refId
            """)
    Stream<ReferenceQuantityProjection> sumAllocatedQuantityByReferenceIds(
            @Param("companyId") Long companyId,
            @Param("taskType") String taskType,
            @Param("excludedTaskStatuses") Set<Integer> excludedTaskStatuses,
            @Param("cancelledLineState") String cancelledLineState,
            @Param("refIds") Set<Long> refIds
    );

    @Query("""
            SELECT taskLine.refId AS refId,
                   SUM(taskLine.quantity) AS plannedQuantity,
                   SUM(COALESCE(taskLine.executedQuantity, 0)) AS executedQuantity
            FROM WmsTaskLine taskLine
            JOIN WmsTask task ON task.id = taskLine.taskId
            WHERE task.companyId = :companyId
              AND taskLine.companyId = :companyId
              AND task.taskType = :taskType
              AND task.status NOT IN :excludedTaskStatuses
              AND task.state <> :cancelledLineState
              AND taskLine.refId IN :refIds
              AND taskLine.state <> :cancelledLineState
            GROUP BY taskLine.refId
            """)
    Stream<PutAwayProgressProjection> sumPutAwayProgressByReferenceIds(
            @Param("companyId") Long companyId,
            @Param("taskType") String taskType,
            @Param("excludedTaskStatuses") Set<Integer> excludedTaskStatuses,
            @Param("cancelledLineState") String cancelledLineState,
            @Param("refIds") Set<Long> refIds
    );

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
