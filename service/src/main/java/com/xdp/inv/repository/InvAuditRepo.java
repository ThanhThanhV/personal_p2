package com.xdp.inv.repository;

import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.model.InvAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

@Repository
public interface InvAuditRepo extends JpaRepository<InvAudit, Long> {

    /**
     * Tìm kiếm InvStatistic theo companyId và các điều kiện lọc
     */
    @Query("""
                SELECT DISTINCT
                    ia.id AS id,
                    ia.code AS code,
                    ia.name AS name,
                    ia.period AS period,
                    ia.fromDate AS fromDate,
                    ia.toDate AS toDate,
                    null AS warehouseId,
                    ia.warehouseCode AS warehouseCode,
                    null AS siteId,
                    ia.siteCode AS siteCode,
                    ia.purpose AS purpose,
                    ia.description AS description,
                    i.involveId AS involveId,
                    ia.responsibleId AS responsibleId,
                    ia.state AS state,
                    ia.status AS status,
                    ia.createBy AS createBy,
                    ia.createDate AS createDate,
                    ia.updateBy AS updateBy,
                    ia.modifiedDate AS modifiedDate
                FROM InvAudit ia
                LEFT JOIN Involve i ON i.entityCode = ia.code AND i.role = 'admin'
                WHERE ia.companyId = :cid
                  AND ('#' = :code OR ia.code LIKE CONCAT('%', :code, '%'))
                  AND ('#' = :period OR ia.period LIKE CONCAT('%', :period, '%'))
                  AND (CAST(:fromDate AS timestamp) IS NULL OR ia.fromDate >= :fromDate)
                  AND (CAST(:toDate AS timestamp) IS NULL OR ia.toDate <= :toDate)
                  AND ('#' = :siteCode OR ia.siteCode = :siteCode)
                  AND ('#' = :warehouseCode OR ia.warehouseCode = :warehouseCode)
                  AND ('#' IN :creators OR ia.createBy IN :creators)
                  AND (-1 = :status OR ia.status = :status)
                  AND (
                       (EXISTS (
                            SELECT 1
                            FROM Involve i
                            JOIN Site s ON s.code = i.entityCode
                            WHERE i.companyId = :cid
                            	AND i.entity = 'Site'
                            	AND (s.code = ia.siteCode)
                            	AND i.involveId = :uid
                            	AND (
                            		i.role = 'admin'
                            		OR (
                            			i.role = 'member'
                            			AND (
                            				(s.permission = 'READ_ONLY' AND ia.createBy = :uid)
                            				OR (s.permission = 'READ_GROUP')
                            			)
                            		)
                            	)
                            )
                       )
                       OR (ia.createBy = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM WorkflowTask wt
                            INNER JOIN WorkflowTaskInvolve wi ON wt.id = wi.taskId
                            WHERE wt.rootId = ia.id
                                AND wi.involveType = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involveId = :uid)
                       )
                )
                ORDER BY ia.createDate DESC
            """)
    Page<InvAuditResponse> search(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("code") String code,
            @Param("siteCode") String siteCode,
            @Param("warehouseCode") String warehouseCode,
            @Param("period") String period,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
                SELECT DISTINCT
                    ia.id AS id,
                    ia.code AS code,
                    ia.name AS name,
                    ia.period AS period,
                    ia.fromDate AS fromDate,
                    ia.toDate AS toDate,
                    null AS warehouseId,
                    ia.warehouseCode AS warehouseCode,
                    null AS siteId,
                    ia.siteCode AS siteCode,
                    ia.purpose AS purpose,
                    ia.description AS description,
                    i.involveId AS involveId,
                    ia.responsibleId AS responsibleId,
                    ia.state AS state,
                    ia.status AS status,
                    ia.createBy AS createBy,
                    ia.createDate AS createDate,
                    ia.updateBy AS updateBy,
                    ia.modifiedDate AS modifiedDate
                FROM InvAudit ia
                LEFT JOIN Involve i ON i.entityCode = ia.code AND i.role = 'admin'
                WHERE ia.companyId = :cid
                  AND ('#' = :code OR ia.code LIKE CONCAT('%', :code, '%'))
                  AND ('#' = :period OR ia.period LIKE CONCAT('%', :period, '%'))
                  AND (CAST(:fromDate AS timestamp) IS NULL OR ia.fromDate >= :fromDate)
                  AND (CAST(:toDate AS timestamp) IS NULL OR ia.toDate <= :toDate)
                  AND ('#' = :siteCode OR ia.siteCode = :siteCode)
                  AND ('#' = :warehouseCode OR ia.warehouseCode = :warehouseCode)
                  AND ('#' IN :creators OR ia.createBy IN :creators)
                  AND (-1 = :status OR ia.status = :status)
                  AND (
                  (:statusWork = 0 AND ia.createBy = :uid)
                   OR (:statusWork IN (1, 2)
                    AND EXISTS (
                        SELECT 1
                        FROM WorkflowTask wt
                        INNER JOIN WorkflowTaskInvolve wi ON wt.id = wi.taskId
                        WHERE wt.rootId = ia.id
                            AND wi.involveType = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involveId = :uid
                            AND (
                                (:statusWork = 1 AND wt.status = 0)
                                OR (:statusWork = 2 AND wt.status IN (1, 3))
                            )
                        )
                    )
                 )
                ORDER BY ia.createDate DESC
            """)
    Page<InvAuditResponse> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("code") String code,
            @Param("siteCode") String siteCode,
            @Param("warehouseCode") String warehouseCode,
            @Param("period") String period,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            @Param("statusWork") Integer statusWork,
            Pageable pageable
    );

    @Query("""
                SELECT
                    COUNT(ia.id) AS countAll,
                    SUM(
                        CASE WHEN EXISTS (
                            SELECT 1
                            FROM WorkflowTask wt
                            INNER JOIN WorkflowTaskInvolve wi ON wt.id = wi.taskId
                            WHERE wt.rootId = ia.id
                                AND wi.involveType = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involveId = :uid
                                AND wt.status = 0
                        ) THEN 1 ELSE 0 END
                    ) AS countPending,
                    SUM(
                        CASE WHEN EXISTS (
                            SELECT 1
                            FROM WorkflowTask wt
                            INNER JOIN WorkflowTaskInvolve wi ON wt.id = wi.taskId
                            WHERE wt.rootId = ia.id
                                AND wi.involveType = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involveId = :uid
                                AND wt.status IN (1, 3)
                        ) THEN 1 ELSE 0 END
                    ) AS countApproved,
                    SUM(
                        CASE WHEN ia.createBy = :uid THEN 1 ELSE 0 END
                    ) AS countRequest

                FROM InvAudit ia
                WHERE ia.companyId = :cid
                   AND (
                       (EXISTS (
                            SELECT 1
                            FROM Involve i
                            JOIN Site s ON s.code = i.entityCode
                            WHERE i.companyId = :cid
                            	AND i.entity = 'Site'
                            	AND (i.entityCode = ia.siteCode)
                            	AND i.involveId = :uid
                            	AND (
                            		i.role = 'admin'
                            		OR (
                            			i.role = 'member'
                            			AND (
                            				(s.permission = 'READ_ONLY' AND ia.createBy = :uid)
                            				OR (s.permission = 'READ_GROUP')
                            			)
                            		)
                            	)
                            )
                       )
                       OR (ia.createBy = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM WorkflowTask wt
                            INNER JOIN WorkflowTaskInvolve wi ON wt.id = wi.taskId
                            WHERE wt.rootId = ia.id
                                AND wi.involveType = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involveId = :uid)
                   ))
            """)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid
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

    @Query("SELECT s FROM InvAudit s WHERE s.companyId = :cid AND s.code = :code")
    Optional<InvAudit> getByCode(@Param("cid") Long cid, @Param("code") String code);

    @Query("""
            SELECT ia
            FROM InvAudit ia
            WHERE ia.companyId = :cid
              AND (ia.id = :id)
            """)
    Optional<InvAudit> findByCompanyIdAndId(Long cid, Long id);

    @Query("""
            SELECT COUNT(ia.id)
            FROM InvAudit ia
            WHERE ia.companyId = :cid
              AND ia.status = 2
              AND EXISTS (
                    SELECT 1
                    FROM WorkflowTask wt
                    INNER JOIN WorkflowTaskInvolve wi ON wt.id = wi.taskId
                    WHERE wt.rootId = ia.id
                      AND wi.involveType = 'user'
                      AND wi.role = 'responsible'
                      AND wi.involveId = :createBy
                      AND wt.status = 0
              )
            """)
    long countPending(Long cid, String createBy);

    @Query("""
            SELECT ia
            FROM InvAudit ia
            WHERE ia.companyId = :companyId
              AND ia.status = :status
              AND (ia.code LIKE CONCAT('%', :keyword, '%') OR ia.name LIKE CONCAT('%', :keyword, '%') OR :keyword = '#')
            """)
    Page<InvAudit> searchActiveAudits(
            @Param("companyId") Long companyId,
            @Param("status") Integer status,
            @Param("keyword") String keyword,
            Pageable pageable
    );
}
