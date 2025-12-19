package com.xdp.inv.repository;

import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.model.InvAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.Optional;
import java.util.Set;

@Repository
public interface InvAuditRepo extends JpaRepository<InvAudit, Long> {

    /**
     * Tìm kiếm InvStatistic theo companyId và các điều kiện lọc
     */
    @Query("""
                SELECT DISTINCT
                    stat.id AS id,
                    stat.code AS code,
                    stat.name AS name,
                    stat.period AS period,
                    stat.fromDate AS fromDate,
                    stat.toDate AS toDate,
                    stat.warehouseId AS warehouseId,
                    stat.siteId AS siteId,
                    stat.purpose AS purpose,
                    stat.description AS description,
                    i.involveId AS involveId,
                    stat.responsibleId AS responsibleId,
                    stat.processInstanceId AS processInstanceId,
                    stat.state AS state,
                    stat.status AS status,
                    stat.createBy AS createBy,
                    stat.createDate AS createDate,
                    stat.updateBy AS updateBy,
                    stat.modifiedDate AS modifiedDate
                FROM InvAudit stat
                LEFT JOIN Involve i ON i.entityId = stat.id AND i.role = 'admin'
                WHERE stat.companyId = :companyId
                  AND ('#' = :code OR stat.code LIKE CONCAT('%', :code, '%'))
                  AND ('#' = :period OR stat.period LIKE CONCAT('%', :period, '%'))
                  AND (CAST(:fromDate AS timestamp) IS NULL OR stat.fromDate >= :fromDate)
                  AND (CAST(:toDate AS timestamp) IS NULL OR stat.toDate <= :toDate)
                  AND (-1 = :siteId OR stat.siteId = :siteId)
                  AND (-1 = :warehouseId OR stat.warehouseId = :warehouseId)
                  AND ('#' IN :creators OR stat.createBy IN :creators)
                  AND (-1 = :status OR stat.status = :status)
                  AND (-1 IN :taskStatuses OR
                    EXISTS (
                        SELECT 1 FROM WorkflowActivity wa
                        INNER JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                            AND wt.status IN (:taskStatuses)
                        WHERE wa.companyId = :cid
                            AND wa.workflowProcessInstanceId = stat.processInstanceId
                    )
                )
                ORDER BY stat.createDate DESC
            """)
    Page<InvAuditResponse> search(
            @Param("companyId") Long companyId,
            @Param("code") String code,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            @Param("taskStatuses") Set<Integer> taskStatuses,
            Pageable pageable
    );

    /**
     * Kiểm tra code đã tồn tại chưa
     */
    boolean existsByCodeAndCompanyId(String code, Long companyId);

    /**
     * Tìm InvStatistic theo ID và trả về projection
     */
    @Query("SELECT s FROM InvAudit s " +
            "WHERE s.id = :id AND s.companyId = :companyId")
    Optional<InvAudit> findByIdAndCompanyId(@Param("id") Long id, @Param("companyId") Long companyId);

    @Query("""
            SELECT ia
            FROM InvAudit ia
            WHERE ia.companyId = :cid
              AND (ia.processInstanceId = :processInstanceId
                   OR (:processInstanceId = 0L AND ia.id = :id))
              AND (ia.id = :id
                   OR (:id = 0 AND ia.processInstanceId = :processInstanceId))
            """)
    Optional<InvAudit> findByCompanyIdAndIdOrProcessInstanceId(Long cid, Long id, Long processInstanceId);

    @Query("""
            SELECT COUNT(ia.id)
            FROM InvAudit ia
            WHERE ia.companyId = :cid
              AND ia.status = 2
              AND ia.processInstanceId IN (
                    SELECT wa.workflowProcessInstanceId
                    FROM WorkflowActivity wa
                         INNER JOIN WorkflowTask wt
                                ON wt.workflowActivityId = wa.id
                               AND wt.responsibleId = :createBy
                               AND wt.status = 0
                    WHERE wa.companyId = :cid
              )
            """)
    long countPending(Long cid, String createBy);

}
