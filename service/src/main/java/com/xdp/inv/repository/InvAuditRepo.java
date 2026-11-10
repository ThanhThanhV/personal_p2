package com.xdp.inv.repository;

import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.mobile.dto.response.InvAuditMobileResponse;
import com.xdp.inv.model.InvAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.Set;

@Repository
public interface InvAuditRepo extends JpaRepository<InvAudit, Long> {

    List<InvAudit> findByCompanyIdAndCode(Long companyId, String code);

    List<InvAudit> findByCompanyIdAndCodeIn(Long companyId, Collection<String> codes);

    List<InvAudit> findByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    /**
     * Tìm kiếm InvStatistic theo companyId và các điều kiện lọc
     */
    /** Giai đoạn 2: query cũ đọc danh mục và quyền tại Kho, giữ để đối chiếu.
    @Query(value = """
                SELECT DISTINCT
                    ia.id AS id,
                    ia.code AS code,
                    ia.name AS name,
                    ia.period AS period,
                    ia.location_id AS locationId,
                    location.code AS locationCode,
                    ia.from_date AS fromDate,
                    ia.to_date AS toDate,
                    warehouse.code AS warehouseCode,
                    site.code AS siteCode,
                    ia.purpose AS purpose,
                    ia.description AS description,
                    i.involve_id AS involveId,
                    ia.responsible_id AS responsibleId,
                    ia.state AS state,
                    ia.status AS status,
                    ia.create_by AS createBy,
                    ia.create_date AS createDate,
                    ia.update_by AS updateBy,
                    ia.modified_date AS modifiedDate
                FROM {h-schema}inv_audit ia
                INNER JOIN {h-schema}site site
                    ON site.id = ia.site_id AND site.company_id = ia.company_id
                INNER JOIN {h-schema}warehouse warehouse
                    ON warehouse.id = ia.warehouse_id AND warehouse.company_id = ia.company_id
                LEFT JOIN {h-schema}warehouse_location location
                    ON location.id = ia.location_id AND location.company_id = ia.company_id
                LEFT JOIN {h-schema}involve i
                    ON i.entity_id = ia.site_id
                   AND i.entity = 'Site'
                   AND i.company_id = ia.company_id
                   AND i.role = 'admin'
                WHERE ia.company_id = :cid
                  AND (
                        COALESCE(:code, '#') = '#'
                        OR ia.code LIKE CONCAT(
                            '%',
                            COALESCE(:code, ''),
                            '%'
                        )
                  )
                  AND (
                        COALESCE(:period, '#') = '#'
                        OR ia.period LIKE CONCAT(
                            '%',
                            COALESCE(:period, ''),
                            '%'
                        )
                  )
                  AND (
                        CAST(:fromDate AS timestamp) IS NULL
                        OR ia.from_date >= :fromDate
                  )
                  AND (
                        CAST(:toDate AS timestamp) IS NULL
                        OR ia.to_date <= :toDate
                  )
                  AND (
                        -1 = :siteId
                        OR ia.site_id = :siteId
                  )
                  AND (
                        -1 = :warehouseId
                        OR ia.warehouse_id = :warehouseId
                  )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
                  AND (
                        '#' IN (:creators)
                        OR ia.create_by IN (:creators)
                  )
                  AND (
                        -1 = :status
                        OR ia.status = :status
                  )
                  AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}involve si
                            INNER JOIN {h-schema}site s
                                ON s.id = si.entity_id
                            WHERE si.company_id = :cid
                              AND si.entity = 'Site'
                              AND s.id = ia.site_id
                              AND si.involve_id = :uid
                              AND (
                                    si.role = 'admin'
                                    OR (
                                        si.role = 'member'
                                        AND (
                                            (
                                                s.permission = 'READ_ONLY'
                                                AND ia.create_by = :uid
                                            )
                                            OR s.permission = 'READ_GROUP'
                                        )
                                    )
                              )
                        )
                        OR ia.create_by = :uid
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'user'
                              AND wi.role = 'responsible'
                              AND wi.involve_id = :uid
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg
                                ON wi.involve_id = wg.code
                               AND wg.company_id = :cid
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(
                                    wg.involve_ids,
                                    :uid
                                  ) IS NOT NULL
                        )
                  )
                ORDER BY ia.create_date DESC
            """,
            nativeQuery = true)
    Page<InvAuditResponse> search(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("code") String code,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("period") String period,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            Pageable pageable
    );
     */
    @Query(value = """
                SELECT DISTINCT
                    ia.id AS id,
                    ia.site_id AS siteId, ia.warehouse_id AS warehouseId,
                    ia.code AS code,
                    ia.name AS name,
                    ia.period AS period,
                    ia.location_id AS locationId,
                    ia.from_date AS fromDate,
                    ia.to_date AS toDate,
                    ia.purpose AS purpose,
                    ia.description AS description,
                    NULL::text AS involveId,
                    ia.responsible_id AS responsibleId,
                    ia.state AS state,
                    ia.status AS status,
                    ia.create_by AS createBy,
                    ia.create_date AS createDate,
                    ia.update_by AS updateBy,
                    ia.modified_date AS modifiedDate
                FROM {h-schema}inv_audit ia
                WHERE ia.company_id = :cid
                  AND (
                        COALESCE(:code, '#') = '#'
                        OR ia.code LIKE CONCAT(
                            '%',
                            COALESCE(:code, ''),
                            '%'
                        )
                  )
                  AND (
                        COALESCE(:period, '#') = '#'
                        OR ia.period LIKE CONCAT(
                            '%',
                            COALESCE(:period, ''),
                            '%'
                        )
                  )
                  AND (
                        CAST(:fromDate AS timestamp) IS NULL
                        OR ia.from_date >= :fromDate
                  )
                  AND (
                        CAST(:toDate AS timestamp) IS NULL
                        OR ia.to_date <= :toDate
                  )
                  AND (
                        -1 = :siteId
                        OR ia.site_id = :siteId
                  )
                  AND (
                        -1 = :warehouseId
                        OR ia.warehouse_id = :warehouseId
                  )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
                  AND (
                        '#' IN (:creators)
                        OR ia.create_by IN (:creators)
                  )
                  AND (
                        -1 = :status
                        OR ia.status = :status
                  )
                  AND (
                        ia.site_id IN (:readSiteIds)
                        OR ia.create_by = :uid
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'user'
                              AND wi.role = 'responsible'
                              AND wi.involve_id = :uid
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg
                                ON wi.involve_id = wg.code
                               AND wg.company_id = :cid
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(
                                    wg.involve_ids,
                                    :uid
                                  ) IS NOT NULL
                        )
                  )
                ORDER BY ia.create_date DESC
                """,
            nativeQuery = true)
    Page<InvAuditResponse> search(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("readSiteIds") Set<Long> readSiteIds,
            @Param("code") String code,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("period") String period,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            Pageable pageable
    );

    /** Giai đoạn 2: query cũ đọc danh mục và quyền tại Kho, giữ để đối chiếu.
    @Query(value = """
                SELECT DISTINCT
                    ia.id AS id,
                    ia.code AS code,
                    ia.name AS name,
                    ia.period AS period,
                    ia.location_id AS locationId,
                    location.code AS locationCode,
                    ia.from_date AS fromDate,
                    ia.to_date AS toDate,
                    warehouse.code AS warehouseCode,
                    site.code AS siteCode,
                    ia.purpose AS purpose,
                    ia.description AS description,
                    i.involve_id AS involveId,
                    ia.responsible_id AS responsibleId,
                    ia.state AS state,
                    ia.status AS status,
                    ia.create_by AS createBy,
                    ia.create_date AS createDate,
                    ia.update_by AS updateBy,
                    ia.modified_date AS modifiedDate
                FROM {h-schema}inv_audit ia
                INNER JOIN {h-schema}site site
                    ON site.id = ia.site_id AND site.company_id = ia.company_id
                INNER JOIN {h-schema}warehouse warehouse
                    ON warehouse.id = ia.warehouse_id AND warehouse.company_id = ia.company_id
                LEFT JOIN {h-schema}warehouse_location location
                    ON location.id = ia.location_id AND location.company_id = ia.company_id
                LEFT JOIN {h-schema}involve i
                    ON i.entity_id = ia.site_id
                   AND i.entity = 'Site'
                   AND i.company_id = ia.company_id
                   AND i.role = 'admin'
                WHERE ia.company_id = :cid
                  AND (
                        COALESCE(:code, '#') = '#'
                        OR ia.code LIKE CONCAT(
                            '%',
                            COALESCE(:code, ''),
                            '%'
                        )
                  )
                  AND (
                        COALESCE(:period, '#') = '#'
                        OR ia.period LIKE CONCAT(
                            '%',
                            COALESCE(:period, ''),
                            '%'
                        )
                  )
                  AND (
                        CAST(:fromDate AS timestamp) IS NULL
                        OR ia.from_date >= :fromDate
                  )
                  AND (
                        CAST(:toDate AS timestamp) IS NULL
                        OR ia.to_date <= :toDate
                  )
                  AND (
                        -1 = :siteId
                        OR ia.site_id = :siteId
                  )
                  AND (
                        -1 = :warehouseId
                        OR ia.warehouse_id = :warehouseId
                  )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
                  AND (
                        '#' IN (:creators)
                        OR ia.create_by IN (:creators)
                  )
                  AND (
                        -1 = :status
                        OR ia.status = :status
                  )
                  AND (
                        (
                            :statusWork = 0
                            AND ia.create_by = :uid
                        )
                        OR (
                            :statusWork IN (1, 2)
                            AND (
                                EXISTS (
                                    SELECT 1
                                    FROM {h-schema}workflow_task wt
                                    INNER JOIN {h-schema}workflow_task_involve wi
                                        ON wt.id = wi.task_id
                                    WHERE wt.root_id = ia.id
                                      AND wi.involve_type = 'user'
                                      AND wi.role = 'responsible'
                                      AND wi.involve_id = :uid
                                      AND (
                                            (
                                                :statusWork = 1
                                                AND wt.status IN (0, 1)
                                            )
                                            OR (
                                                :statusWork = 2
                                                AND wt.status IN (2, 3)
                                            )
                                      )
                                )
                                OR EXISTS (
                                    SELECT 1
                                    FROM {h-schema}workflow_task wt
                                    INNER JOIN {h-schema}workflow_task_involve wi
                                        ON wt.id = wi.task_id
                                    INNER JOIN {h-schema}workflow_group wg
                                        ON wi.involve_id = wg.code
                                       AND wg.company_id = :cid
                                    WHERE wt.root_id = ia.id
                                      AND wi.involve_type = 'group'
                                      AND wi.role = 'responsible'
                                      AND array_position(
                                            wg.involve_ids,
                                            :uid
                                          ) IS NOT NULL
                                      AND (
                                            (
                                                :statusWork = 1
                                                AND wt.status IN (0, 1)
                                            )
                                            OR (
                                                :statusWork = 2
                                                AND wt.status IN (2, 3)
                                            )
                                      )
                                )
                            )
                        )
                  )
                ORDER BY ia.create_date DESC
            """,
            nativeQuery = true)
    Page<InvAuditResponse> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("code") String code,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("period") String period,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            @Param("statusWork") Integer statusWork,
            Pageable pageable
    );
     */
    @Query(value = """
                SELECT DISTINCT
                    ia.id AS id,
                    ia.site_id AS siteId, ia.warehouse_id AS warehouseId,
                    ia.code AS code,
                    ia.name AS name,
                    ia.period AS period,
                    ia.location_id AS locationId,
                    ia.from_date AS fromDate,
                    ia.to_date AS toDate,
                    ia.purpose AS purpose,
                    ia.description AS description,
                    NULL::text AS involveId,
                    ia.responsible_id AS responsibleId,
                    ia.state AS state,
                    ia.status AS status,
                    ia.create_by AS createBy,
                    ia.create_date AS createDate,
                    ia.update_by AS updateBy,
                    ia.modified_date AS modifiedDate
                FROM {h-schema}inv_audit ia
                WHERE ia.company_id = :cid
                  AND (
                        COALESCE(:code, '#') = '#'
                        OR ia.code LIKE CONCAT(
                            '%',
                            COALESCE(:code, ''),
                            '%'
                        )
                  )
                  AND (
                        COALESCE(:period, '#') = '#'
                        OR ia.period LIKE CONCAT(
                            '%',
                            COALESCE(:period, ''),
                            '%'
                        )
                  )
                  AND (
                        CAST(:fromDate AS timestamp) IS NULL
                        OR ia.from_date >= :fromDate
                  )
                  AND (
                        CAST(:toDate AS timestamp) IS NULL
                        OR ia.to_date <= :toDate
                  )
                  AND (
                        -1 = :siteId
                        OR ia.site_id = :siteId
                  )
                  AND (
                        -1 = :warehouseId
                        OR ia.warehouse_id = :warehouseId
                  )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
                  AND (
                        '#' IN (:creators)
                        OR ia.create_by IN (:creators)
                  )
                  AND (
                        -1 = :status
                        OR ia.status = :status
                  )
                  AND (
                        (
                            :statusWork = 0
                            AND ia.create_by = :uid
                        )
                        OR (
                            :statusWork IN (1, 2)
                            AND (
                                EXISTS (
                                    SELECT 1
                                    FROM {h-schema}workflow_task wt
                                    INNER JOIN {h-schema}workflow_task_involve wi
                                        ON wt.id = wi.task_id
                                    WHERE wt.root_id = ia.id
                                      AND wi.involve_type = 'user'
                                      AND wi.role = 'responsible'
                                      AND wi.involve_id = :uid
                                      AND (
                                            (
                                                :statusWork = 1
                                                AND wt.status IN (0, 1)
                                            )
                                            OR (
                                                :statusWork = 2
                                                AND wt.status IN (2, 3)
                                            )
                                      )
                                )
                                OR EXISTS (
                                    SELECT 1
                                    FROM {h-schema}workflow_task wt
                                    INNER JOIN {h-schema}workflow_task_involve wi
                                        ON wt.id = wi.task_id
                                    INNER JOIN {h-schema}workflow_group wg
                                        ON wi.involve_id = wg.code
                                       AND wg.company_id = :cid
                                    WHERE wt.root_id = ia.id
                                      AND wi.involve_type = 'group'
                                      AND wi.role = 'responsible'
                                      AND array_position(
                                            wg.involve_ids,
                                            :uid
                                          ) IS NOT NULL
                                      AND (
                                            (
                                                :statusWork = 1
                                                AND wt.status IN (0, 1)
                                            )
                                            OR (
                                                :statusWork = 2
                                                AND wt.status IN (2, 3)
                                            )
                                      )
                                )
                            )
                        )
                  )
                ORDER BY ia.create_date DESC
                """,
            nativeQuery = true)
    Page<InvAuditResponse> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("code") String code,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("period") String period,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("creators") Set<String> creators,
            @Param("status") Integer status,
            @Param("statusWork") Integer statusWork,
            Pageable pageable
    );

    /** Giai đoạn 2: query cũ đọc danh mục và quyền tại Kho, giữ để đối chiếu.
    @Query(value = """
                SELECT
                    COUNT(ia.id) AS countAll,

                    COALESCE(
                        SUM(
                            CASE
                                WHEN (
                                    EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'user'
                                          AND wi.role = 'responsible'
                                          AND wi.involve_id = :uid
                                          AND wt.status IN (0, 1)
                                    )
                                    OR EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        INNER JOIN {h-schema}workflow_group wg
                                            ON wi.involve_id = wg.code
                                           AND wg.company_id = :cid
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'group'
                                          AND wi.role = 'responsible'
                                          AND array_position(
                                                wg.involve_ids,
                                                :uid
                                              ) IS NOT NULL
                                          AND wt.status IN (0, 1)
                                    )
                                )
                                THEN 1
                                ELSE 0
                            END
                        ),
                        0
                    ) AS countPending,

                    COALESCE(
                        SUM(
                            CASE
                                WHEN (
                                    EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'user'
                                          AND wi.role = 'responsible'
                                          AND wi.involve_id = :uid
                                          AND wt.status IN (2, 3)
                                    )
                                    OR EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        INNER JOIN {h-schema}workflow_group wg
                                            ON wi.involve_id = wg.code
                                           AND wg.company_id = :cid
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'group'
                                          AND wi.role = 'responsible'
                                          AND array_position(
                                                wg.involve_ids,
                                                :uid
                                              ) IS NOT NULL
                                          AND wt.status IN (2, 3)
                                    )
                                )
                                THEN 1
                                ELSE 0
                            END
                        ),
                        0
                    ) AS countApproved,

                    COALESCE(
                        SUM(
                            CASE
                                WHEN ia.create_by = :uid
                                    THEN 1
                                ELSE 0
                            END
                        ),
                        0
                    ) AS countRequest

                FROM {h-schema}inv_audit ia

                WHERE ia.company_id = :cid
                  AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}involve i
                            INNER JOIN {h-schema}site s
                                ON s.id = i.entity_id
                            WHERE i.company_id = :cid
                              AND i.entity = 'Site'
                              AND s.id = ia.site_id
                              AND i.involve_id = :uid
                              AND (
                                    i.role = 'admin'
                                    OR (
                                        i.role = 'member'
                                        AND (
                                            (
                                                s.permission = 'READ_ONLY'
                                                AND ia.create_by = :uid
                                            )
                                            OR s.permission = 'READ_GROUP'
                                        )
                                    )
                              )
                        )
                        OR ia.create_by = :uid
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'user'
                              AND wi.role = 'responsible'
                              AND wi.involve_id = :uid
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg
                                ON wi.involve_id = wg.code
                               AND wg.company_id = :cid
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(
                                    wg.involve_ids,
                                    :uid
                                  ) IS NOT NULL
                        )
                  )
            """,
            nativeQuery = true)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid
    );
     */
    @Query(value = """
                SELECT
                    COUNT(ia.id) AS countAll,
                    COALESCE(
                        SUM(
                            CASE
                                WHEN (
                                    EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'user'
                                          AND wi.role = 'responsible'
                                          AND wi.involve_id = :uid
                                          AND wt.status IN (0, 1)
                                    )
                                    OR EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        INNER JOIN {h-schema}workflow_group wg
                                            ON wi.involve_id = wg.code
                                           AND wg.company_id = :cid
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'group'
                                          AND wi.role = 'responsible'
                                          AND array_position(
                                                wg.involve_ids,
                                                :uid
                                              ) IS NOT NULL
                                          AND wt.status IN (0, 1)
                                    )
                                )
                                THEN 1
                                ELSE 0
                            END
                        ),
                        0
                    ) AS countPending,
                    COALESCE(
                        SUM(
                            CASE
                                WHEN (
                                    EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'user'
                                          AND wi.role = 'responsible'
                                          AND wi.involve_id = :uid
                                          AND wt.status IN (2, 3)
                                    )
                                    OR EXISTS (
                                        SELECT 1
                                        FROM {h-schema}workflow_task wt
                                        INNER JOIN {h-schema}workflow_task_involve wi
                                            ON wt.id = wi.task_id
                                        INNER JOIN {h-schema}workflow_group wg
                                            ON wi.involve_id = wg.code
                                           AND wg.company_id = :cid
                                        WHERE wt.root_id = ia.id
                                          AND wi.involve_type = 'group'
                                          AND wi.role = 'responsible'
                                          AND array_position(
                                                wg.involve_ids,
                                                :uid
                                              ) IS NOT NULL
                                          AND wt.status IN (2, 3)
                                    )
                                )
                                THEN 1
                                ELSE 0
                            END
                        ),
                        0
                    ) AS countApproved,
                    COALESCE(
                        SUM(
                            CASE
                                WHEN ia.create_by = :uid
                                    THEN 1
                                ELSE 0
                            END
                        ),
                        0
                    ) AS countRequest
                FROM {h-schema}inv_audit ia
                WHERE ia.company_id = :cid
                  AND (
                        ia.site_id IN (:readSiteIds)
                        OR ia.create_by = :uid
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'user'
                              AND wi.role = 'responsible'
                              AND wi.involve_id = :uid
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg
                                ON wi.involve_id = wg.code
                               AND wg.company_id = :cid
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(
                                    wg.involve_ids,
                                    :uid
                                  ) IS NOT NULL
                        )
                  )
                """,
            nativeQuery = true)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("readSiteIds") Set<Long> readSiteIds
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

    @Query(value = """
            SELECT COUNT(ia.id)
            FROM {h-schema}inv_audit ia
            WHERE ia.company_id = :cid
              AND ia.status = 2
              AND (
              EXISTS (
                    SELECT 1
                    FROM {h-schema}workflow_task wt
                    INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                    WHERE wt.root_id = ia.id
                      AND wi.involve_type = 'user'
                      AND wi.role = 'responsible'
                      AND wi.involve_id = :createBy
                      AND wt.status IN (0, 1)
              )
              OR EXISTS (
                    SELECT 1
                    FROM {h-schema}workflow_task wt
                    INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                    INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                    WHERE wt.root_id = ia.id
                      AND wi.involve_type = 'group'
                      AND wi.role = 'responsible'
                      AND array_position(wg.involve_ids, :createBy) IS NOT NULL
                      AND wt.status IN (0, 1)
              )
              )
            """, nativeQuery = true)
    long countPending(Long cid, String createBy);

    /** Giai đoạn 2: query cũ đọc danh mục và quyền tại Kho, giữ để đối chiếu.
    @Query(value = """
        SELECT DISTINCT
            ia.id AS id,
            ia.status AS status,
            ia.code AS code,
            site.id AS siteId,
            warehouse.id AS warehouseId,
            ia.location_id AS locationId,
            location.code AS locationCode,
            ia.from_date AS fromDate,
            ia.to_date AS toDate,
            ia.create_date
        FROM {h-schema}inv_audit ia
        INNER JOIN {h-schema}site site
            ON site.id = ia.site_id AND site.company_id = ia.company_id
        INNER JOIN {h-schema}warehouse warehouse
            ON warehouse.id = ia.warehouse_id AND warehouse.company_id = ia.company_id
        LEFT JOIN {h-schema}warehouse_location location
                    ON location.id = ia.location_id AND location.company_id = ia.company_id
                LEFT JOIN {h-schema}involve i
            ON i.entity_id = ia.site_id
           AND i.entity = 'Site'
           AND i.company_id = ia.company_id
           AND i.role = 'admin'
        WHERE ia.company_id = :cid
          AND (
                COALESCE(:keyword, '#') = '#'
                OR ia.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
                OR site.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
                OR warehouse.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
          )
          AND (
                CAST(:fromDate AS timestamp) IS NULL
                OR ia.from_date >= :fromDate
          )
          AND (
                CAST(:toDate AS timestamp) IS NULL
                OR ia.to_date <= :toDate
          )
          AND (
                -1 = :siteId
                OR ia.site_id = :siteId
          )
          AND (
                -1 = :warehouseId
                OR ia.warehouse_id = :warehouseId
          )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
          AND (
                -1 = :status
                OR ia.status = :status
          )
          AND (
                EXISTS (
                    SELECT 1
                    FROM {h-schema}involve si
                    INNER JOIN {h-schema}site s
                        ON s.id = si.entity_id
                    WHERE si.company_id = :cid
                      AND si.entity = 'Site'
                      AND s.id = ia.site_id
                      AND si.involve_id = :uid
                      AND (
                            si.role = 'admin'
                            OR (
                                si.role = 'member'
                                AND (
                                    (
                                        s.permission = 'READ_ONLY'
                                        AND ia.create_by = :uid
                                    )
                                    OR s.permission = 'READ_GROUP'
                                )
                            )
                      )
                )
                OR ia.create_by = :uid
                OR EXISTS (
                    SELECT 1
                    FROM {h-schema}workflow_task wt
                    INNER JOIN {h-schema}workflow_task_involve wi
                        ON wt.id = wi.task_id
                    WHERE wt.root_id = ia.id
                      AND wi.involve_type = 'user'
                      AND wi.role = 'responsible'
                      AND wi.involve_id = :uid
                )
                OR EXISTS (
                    SELECT 1
                    FROM {h-schema}workflow_task wt
                    INNER JOIN {h-schema}workflow_task_involve wi
                        ON wt.id = wi.task_id
                    INNER JOIN {h-schema}workflow_group wg
                        ON wi.involve_id = wg.code
                       AND wg.company_id = :cid
                    WHERE wt.root_id = ia.id
                      AND wi.involve_type = 'group'
                      AND wi.role = 'responsible'
                      AND array_position(
                            wg.involve_ids,
                            :uid
                          ) IS NOT NULL
                )
          )
        ORDER BY ia.create_date DESC
        """,
            nativeQuery = true)
    Page<InvAuditMobileResponse> searchMobile(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("status") Integer status,
            @Param("keyword") String keyword,
            Pageable pageable
    );
     */
    @Query(value = """
        SELECT DISTINCT
            ia.id AS id,
            ia.status AS status,
            ia.code AS code,
            ia.site_id AS siteId,
            ia.warehouse_id AS warehouseId,
            ia.location_id AS locationId,
            ia.from_date AS fromDate,
            ia.to_date AS toDate,
            ia.create_date
        FROM {h-schema}inv_audit ia
        WHERE ia.company_id = :cid
          AND (
                COALESCE(:keyword, '#') = '#'
                OR ia.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
                OR ia.site_id IN (:keywordSiteIds)
                OR ia.warehouse_id IN (:keywordWarehouseIds)
          )
          AND (
                CAST(:fromDate AS timestamp) IS NULL
                OR ia.from_date >= :fromDate
          )
          AND (
                CAST(:toDate AS timestamp) IS NULL
                OR ia.to_date <= :toDate
          )
          AND (
                -1 = :siteId
                OR ia.site_id = :siteId
          )
          AND (
                -1 = :warehouseId
                OR ia.warehouse_id = :warehouseId
          )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
          AND (
                -1 = :status
                OR ia.status = :status
          )
          AND (
                ia.site_id IN (:readSiteIds)
                OR ia.create_by = :uid
                OR EXISTS (
                    SELECT 1
                    FROM {h-schema}workflow_task wt
                    INNER JOIN {h-schema}workflow_task_involve wi
                        ON wt.id = wi.task_id
                    WHERE wt.root_id = ia.id
                      AND wi.involve_type = 'user'
                      AND wi.role = 'responsible'
                      AND wi.involve_id = :uid
                )
                OR EXISTS (
                    SELECT 1
                    FROM {h-schema}workflow_task wt
                    INNER JOIN {h-schema}workflow_task_involve wi
                        ON wt.id = wi.task_id
                    INNER JOIN {h-schema}workflow_group wg
                        ON wi.involve_id = wg.code
                       AND wg.company_id = :cid
                    WHERE wt.root_id = ia.id
                      AND wi.involve_type = 'group'
                      AND wi.role = 'responsible'
                      AND array_position(
                            wg.involve_ids,
                            :uid
                          ) IS NOT NULL
                )
          )
        ORDER BY ia.create_date DESC
        """,
            nativeQuery = true)
    Page<InvAuditMobileResponse> searchMobile(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("readSiteIds") Set<Long> readSiteIds,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("status") Integer status,
            @Param("keyword") String keyword,
            @Param("keywordSiteIds") Set<Long> keywordSiteIds,
            @Param("keywordWarehouseIds") Set<Long> keywordWarehouseIds,
            Pageable pageable
    );

    /** Giai đoạn 2: query cũ đọc danh mục và quyền tại Kho, giữ để đối chiếu.
    @Query(value = """
        SELECT DISTINCT
            ia.id AS id,
            ia.status AS status,
            ia.code AS code,
            site.id AS siteId,
            warehouse.id AS warehouseId,
            ia.location_id AS locationId,
            location.code AS locationCode,
            ia.from_date AS fromDate,
            ia.to_date AS toDate,
            ia.create_date
        FROM {h-schema}inv_audit ia
        INNER JOIN {h-schema}site site
            ON site.id = ia.site_id AND site.company_id = ia.company_id
        INNER JOIN {h-schema}warehouse warehouse
            ON warehouse.id = ia.warehouse_id AND warehouse.company_id = ia.company_id
        LEFT JOIN {h-schema}warehouse_location location
                    ON location.id = ia.location_id AND location.company_id = ia.company_id
                LEFT JOIN {h-schema}involve i
            ON i.entity_id = ia.site_id
           AND i.entity = 'Site'
           AND i.company_id = ia.company_id
           AND i.role = 'admin'
        WHERE ia.company_id = :cid
          AND (
                COALESCE(:keyword, '#') = '#'
                OR ia.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
                OR site.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
                OR warehouse.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
          )
          AND (
                CAST(:fromDate AS timestamp) IS NULL
                OR ia.from_date >= :fromDate
          )
          AND (
                CAST(:toDate AS timestamp) IS NULL
                OR ia.to_date <= :toDate
          )
          AND (
                -1 = :siteId
                OR ia.site_id = :siteId
          )
          AND (
                -1 = :warehouseId
                OR ia.warehouse_id = :warehouseId
          )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
          AND (
                -1 = :status
                OR ia.status = :status
          )
          AND (
                (
                    :statusWork = 0
                    AND ia.create_by = :uid
                )
                OR (
                    :statusWork IN (1, 2)
                    AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'user'
                              AND wi.role = 'responsible'
                              AND wi.involve_id = :uid
                              AND (
                                    (
                                        :statusWork = 1
                                        AND wt.status IN (0, 1)
                                    )
                                    OR (
                                        :statusWork = 2
                                        AND wt.status IN (2, 3)
                                    )
                              )
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg
                                ON wi.involve_id = wg.code
                               AND wg.company_id = :cid
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(
                                    wg.involve_ids,
                                    :uid
                                  ) IS NOT NULL
                              AND (
                                    (
                                        :statusWork = 1
                                        AND wt.status IN (0, 1)
                                    )
                                    OR (
                                        :statusWork = 2
                                        AND wt.status IN (2, 3)
                                    )
                              )
                        )
                    )
                )
          )
        ORDER BY ia.create_date DESC
        """,
            nativeQuery = true)
    Page<InvAuditMobileResponse> searchWithTaskMobile(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("status") Integer status,
            @Param("statusWork") Integer statusWork,
            @Param("keyword") String keyword,
            Pageable pageable
    );
     */
    @Query(value = """
        SELECT DISTINCT
            ia.id AS id,
            ia.status AS status,
            ia.code AS code,
            ia.site_id AS siteId,
            ia.warehouse_id AS warehouseId,
            ia.location_id AS locationId,
            ia.from_date AS fromDate,
            ia.to_date AS toDate,
            ia.create_date
        FROM {h-schema}inv_audit ia
        WHERE ia.company_id = :cid
          AND (
                COALESCE(:keyword, '#') = '#'
                OR ia.code LIKE CONCAT(
                    '%',
                    COALESCE(:keyword, ''),
                    '%'
                )
                OR ia.site_id IN (:keywordSiteIds)
                OR ia.warehouse_id IN (:keywordWarehouseIds)
          )
          AND (
                CAST(:fromDate AS timestamp) IS NULL
                OR ia.from_date >= :fromDate
          )
          AND (
                CAST(:toDate AS timestamp) IS NULL
                OR ia.to_date <= :toDate
          )
          AND (
                -1 = :siteId
                OR ia.site_id = :siteId
          )
          AND (
                -1 = :warehouseId
                OR ia.warehouse_id = :warehouseId
          )
                  AND (:locationId = -1 OR ia.location_id = :locationId)
          AND (
                -1 = :status
                OR ia.status = :status
          )
          AND (
                (
                    :statusWork = 0
                    AND ia.create_by = :uid
                )
                OR (
                    :statusWork IN (1, 2)
                    AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'user'
                              AND wi.role = 'responsible'
                              AND wi.involve_id = :uid
                              AND (
                                    (
                                        :statusWork = 1
                                        AND wt.status IN (0, 1)
                                    )
                                    OR (
                                        :statusWork = 2
                                        AND wt.status IN (2, 3)
                                    )
                              )
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi
                                ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg
                                ON wi.involve_id = wg.code
                               AND wg.company_id = :cid
                            WHERE wt.root_id = ia.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(
                                    wg.involve_ids,
                                    :uid
                                  ) IS NOT NULL
                              AND (
                                    (
                                        :statusWork = 1
                                        AND wt.status IN (0, 1)
                                    )
                                    OR (
                                        :statusWork = 2
                                        AND wt.status IN (2, 3)
                                    )
                              )
                        )
                    )
                )
          )
        ORDER BY ia.create_date DESC
        """,
            nativeQuery = true)
    Page<InvAuditMobileResponse> searchWithTaskMobile(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("status") Integer status,
            @Param("statusWork") Integer statusWork,
            @Param("keyword") String keyword,
            @Param("keywordSiteIds") Set<Long> keywordSiteIds,
            @Param("keywordWarehouseIds") Set<Long> keywordWarehouseIds,
            Pageable pageable
    );


    @Query("""
            SELECT DISTINCT CAST(NULL AS Long), audit.siteId, audit.warehouseId, audit.locationId
            FROM InvAudit audit
            WHERE audit.companyId = :cid
              AND (:siteId = -1 OR audit.siteId = :siteId)
              AND (:warehouseId = -1 OR audit.warehouseId = :warehouseId)
              AND (:locationId = -1 OR audit.locationId = :locationId)
              AND (:status = -1 OR audit.status = :status)
              AND (CAST(:fromDate AS timestamp) IS NULL OR audit.fromDate >= :fromDate)
              AND (CAST(:toDate AS timestamp) IS NULL OR audit.toDate <= :toDate)
            """)
    List<Object[]> findCatalogDimensions(@Param("cid") Long cid, @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId, @Param("locationId") Long locationId,
            @Param("status") Integer status, @Param("fromDate") Instant fromDate, @Param("toDate") Instant toDate);

    @Query("""
            SELECT DISTINCT audit.siteId
            FROM InvAudit audit
            WHERE audit.companyId = :cid
            """)
    Set<Long> findSiteIdsByCompany(@Param("cid") Long cid);
}
