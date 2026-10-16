package com.xdp.inv.wms.request.repository;

import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.wms.request.dto.projection.WmsRequestHeaderProjection;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsRequestHeaderRepo extends BaseRepo<WmsRequestHeader, Long> {

    Optional<WmsRequestHeader> findByCompanyIdAndId(Long cid, Long id);

    Optional<WmsRequestHeader> findFirstByCompanyIdAndId(Long cid, Long id);

    Optional<WmsRequestHeader> findByCompanyIdAndCode(Long cid, String code);

    boolean existsByCompanyIdAndCodeIgnoreCase(Long companyId, String code);

    List<WmsRequestHeader> findAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    /**
     * Lọc theo chứng từ nguồn (refType bắt buộc); allRefId = true thì không lọc theo refId.
     * refIds rỗng phải truyền giá trị giả vì "IN ()" lỗi SQL, điều kiện đã được bỏ qua bằng cờ.
     * type null thì không lọc theo loại yêu cầu (nhập/xuất).
     */
    @Query(value = """
            SELECT r FROM WmsRequestHeader r
            WHERE r.companyId = :cid
              AND r.refType = :refType
              AND (:allRefId = true OR r.refId IN :refIds)
              AND (CAST(:type AS String) IS NULL OR UPPER(r.type) = :type)
            """,
            countQuery = """
            SELECT COUNT(r) FROM WmsRequestHeader r
            WHERE r.companyId = :cid
              AND r.refType = :refType
              AND (:allRefId = true OR r.refId IN :refIds)
              AND (CAST(:type AS String) IS NULL OR UPPER(r.type) = :type)
            """)
    Page<WmsRequestHeader> searchByRef(
            @Param("cid") Long cid,
            @Param("refType") String refType,
            @Param("allRefId") boolean allRefId,
            @Param("refIds") Collection<Long> refIds,
            @Param("type") String type,
            Pageable pageable);

    Stream<WmsRequestHeader> streamAllByCompanyIdAndIdIn(
            Long cid,
            Collection<Long> ids
    );

    @Query("SELECT r FROM WmsRequestHeader r WHERE r.companyId = :cid AND r.id IN :ids ORDER BY r.id")
    Stream<WmsRequestHeader> streamAllByCompanyIdAndIdInOrderById(
            @Param("cid") Long cid, @Param("ids") Collection<Long> ids);

    @Query(value = """
            SELECT
                r.id AS id,
                r.company_id AS companyId,
                r.code AS code,
                r.type AS type,
                r.mode AS mode,
                r.state AS state,
                r.cate_request_id AS cateRequestId,
                r.org_id AS orgId,
                r.supplier AS supplier,
                r.expected_date AS expectedDate,
                r.description AS description,
                r.status AS status,
                r.create_by AS createBy,
                r.create_date AS createDate,
                r.update_by AS updateBy,
                r.modified_date AS modifiedDate
            FROM {h-schema}wms_request_header r
            WHERE r.company_id = :cid
              AND (
                  LOWER(CONCAT(
                      COALESCE(r.code, ''),
                      COALESCE(r.supplier, ''),
                      COALESCE(r.description, '')
                  )) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:types) OR r.type IN (:types))
              AND ('#' IN (:modes) OR r.mode IN (:modes))
              AND (-1 IN (:statuses) OR r.status IN (:statuses))
              AND (CAST(:fromDate AS timestamp) IS NULL OR r.create_date >= :fromDate)
              AND (
                  CAST(:toDate AS timestamp) IS NULL
                  OR r.create_date < CAST(:toDate AS timestamp) + INTERVAL '1 day'
              )
            ORDER BY r.create_date DESC
            """, nativeQuery = true)
    Page<WmsRequestHeaderProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("types") Set<String> types,
            @Param("modes") Set<String> modes,
            @Param("statuses") Set<Integer> statuses,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                r.id AS id,
                r.company_id AS companyId,
                r.code AS code,
                r.type AS type,
                r.mode AS mode,
                r.state AS state,
                r.cate_request_id AS cateRequestId,
                r.org_id AS orgId,
                r.supplier AS supplier,
                r.expected_date AS expectedDate,
                r.description AS description,
                r.status AS status,
                r.create_by AS createBy,
                r.create_date AS createDate,
                r.update_by AS updateBy,
                r.modified_date AS modifiedDate
            FROM {h-schema}wms_request_header r
            WHERE r.company_id = :cid
              AND (
                  LOWER(CONCAT(
                      COALESCE(r.code, ''),
                      COALESCE(r.supplier, ''),
                      COALESCE(r.description, '')
                  )) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:types) OR r.type IN (:types))
              AND ('#' IN (:modes) OR r.mode IN (:modes))
              AND (-1 IN (:statuses) OR r.status IN (:statuses))
              AND (CAST(:fromDate AS timestamp) IS NULL OR r.create_date >= :fromDate)
              AND (
                  CAST(:toDate AS timestamp) IS NULL
                  OR r.create_date < CAST(:toDate AS timestamp) + INTERVAL '1 day'
              )
              AND (
                  (:statusWork = 0 AND r.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = r.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = r.id
                                AND wi.involve_type = 'group'
                                AND wi.role = 'responsible'
                                AND array_position(wg.involve_ids, :uid) IS NOT NULL
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                    )
                  )
              )
            ORDER BY r.create_date DESC
            """, nativeQuery = true)
    Page<WmsRequestHeaderProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("types") Set<String> types,
            @Param("modes") Set<String> modes,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                r.id AS id,
                r.company_id AS companyId,
                r.code AS code,
                r.type AS type,
                r.mode AS mode,
                r.state AS state,
                r.cate_request_id AS cateRequestId,
                r.org_id AS orgId,
                r.supplier AS supplier,
                r.expected_date AS expectedDate,
                r.description AS description,
                r.status AS status,
                r.create_by AS createBy,
                r.create_date AS createDate,
                r.update_by AS updateBy,
                r.modified_date AS modifiedDate
            FROM {h-schema}wms_request_header r
            WHERE r.company_id = :cid
              AND (
                  LOWER(CONCAT(
                      COALESCE(r.code, ''),
                      COALESCE(r.supplier, ''),
                      COALESCE(r.description, '')
                  )) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:types) OR r.type IN (:types))
              AND ('#' IN (:modes) OR r.mode IN (:modes))
              AND (-1 IN (:statuses) OR r.status IN (:statuses))
            ORDER BY r.create_date DESC
            """, nativeQuery = true)
    List<WmsRequestHeaderProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("types") Set<String> types,
            @Param("modes") Set<String> modes,
            @Param("statuses") Set<Integer> statuses
    );

    @Query(value = """
            SELECT
                r.id AS id,
                r.company_id AS companyId,
                r.code AS code,
                r.type AS type,
                r.mode AS mode,
                r.state AS state,
                r.cate_request_id AS cateRequestId,
                r.org_id AS orgId,
                r.supplier AS supplier,
                r.expected_date AS expectedDate,
                r.description AS description,
                r.status AS status,
                r.create_by AS createBy,
                r.create_date AS createDate,
                r.update_by AS updateBy,
                r.modified_date AS modifiedDate
            FROM {h-schema}wms_request_header r
            WHERE r.company_id = :cid
              AND (
                  LOWER(CONCAT(
                      COALESCE(r.code, ''),
                      COALESCE(r.supplier, ''),
                      COALESCE(r.description, '')
                  )) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:types) OR r.type IN (:types))
              AND ('#' IN (:modes) OR r.mode IN (:modes))
              AND (-1 IN (:statuses) OR r.status IN (:statuses))
              AND (
                  (:statusWork = 0 AND r.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = r.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = r.id
                                AND wi.involve_type = 'group'
                                AND wi.role = 'responsible'
                                AND array_position(wg.involve_ids, :uid) IS NOT NULL
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                    )
                  )
              )
            ORDER BY r.create_date DESC
            """, nativeQuery = true)
    List<WmsRequestHeaderProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("types") Set<String> types,
            @Param("modes") Set<String> modes,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork
    );

    @Query(value = """
            SELECT
                COUNT(r.id) AS countAll,
                COALESCE(SUM(
                    CASE WHEN (EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = r.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND wt.status IN (0, 1)
                    ) OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = r.id
                          AND wi.involve_type = 'group'
                          AND wi.role = 'responsible'
                          AND array_position(wg.involve_ids, :uid) IS NOT NULL
                          AND wt.status IN (0, 1)
                    )) THEN 1 ELSE 0 END
                ), 0) AS countPending,
                COALESCE(SUM(
                    CASE WHEN (EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = r.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND wt.status IN (2, 3)
                    ) OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = r.id
                          AND wi.involve_type = 'group'
                          AND wi.role = 'responsible'
                          AND array_position(wg.involve_ids, :uid) IS NOT NULL
                          AND wt.status IN (2, 3)
                    )) THEN 1 ELSE 0 END
                ), 0) AS countApproved,
                COALESCE(SUM(
                    CASE WHEN r.create_by = :uid THEN 1 ELSE 0 END
                ), 0) AS countRequest
            FROM {h-schema}wms_request_header r
            WHERE r.company_id = :cid
              AND ('#' IN (:types) OR r.type IN (:types))
              AND (
                   (r.create_by = :uid)
                   OR (EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = r.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid)
                   )
                   OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = r.id
                          AND wi.involve_type = 'group'
                          AND wi.role = 'responsible'
                          AND array_position(wg.involve_ids, :uid) IS NOT NULL
                   )
              )
            """, nativeQuery = true)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("types") Set<String> types
    );

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND LOWER(r.type) = LOWER(:type)
              AND r.status = :status
              AND (r.state IS NULL OR r.state = :availableState)
              AND ('#' IN :modes OR r.mode IN :modes)
              AND (
                  :keyword = '#'
                  OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(r.supplier) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(r.description) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                  SELECT l.id
                  FROM WmsRequestLine l
                  WHERE l.companyId = :companyId
                    AND l.headerId = r.id
                    AND COALESCE(l.reqQuantity, 0) - (
                        COALESCE(l.executedQuantity, 0)
                        + COALESCE(l.cancelledQuantity, 0)
                        + COALESCE((
                            SELECT SUM(transaction.quantity)
                            FROM InvTransaction transaction
                            JOIN InvHeader header ON header.id = transaction.invHeaderId
                            WHERE transaction.companyId = :companyId
                              AND transaction.refId = l.id
                              AND header.companyId = :companyId
                              AND header.transaction = 'GR'
                              AND header.status IN (2, 5)
                        ), 0)
                    ) > :epsilon
              )
            ORDER BY r.createDate DESC
            """)
    Page<WmsRequestHeader> searchAvailableInbound(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("modes") Collection<String> modes,
            @Param("status") Integer status,
            @Param("availableState") String availableState,
            @Param("epsilon") BigDecimal epsilon,
            Pageable pageable
    );

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND LOWER(r.type) = LOWER(:type)
              AND r.status = :status
              AND r.state = :state
              AND (
                  :keyword = '#'
                  OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(r.description) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                  SELECT allocation.id
                  FROM ItemWarehouseAllocation allocation
                  WHERE allocation.companyId = :companyId
                    AND allocation.headerId = r.id
                    AND allocation.type = :allocationType
                    AND allocation.status = 1
                    AND allocation.state IN :activeStates
                    AND allocation.remainingQuantity > 0
              )
              AND EXISTS (
                  SELECT picking.id
                  FROM WmsRequestFulfillment picking
                  WHERE picking.companyId = :companyId
                    AND picking.requestHeaderId = r.id
                    AND picking.documentType = 'PICKING'
                    AND picking.status = 1
                    AND picking.state NOT IN ('CANCELLED', 'RELEASED')
                    AND COALESCE(picking.pickedQuantity, 0) > COALESCE((
                        SELECT SUM(issue.claimedQuantity)
                        FROM WmsRequestFulfillment issue
                        WHERE issue.companyId = :companyId
                          AND issue.requestLineId = picking.requestLineId
                          AND issue.documentType = 'GI'
                          AND issue.status = 1
                          AND issue.state NOT IN ('CANCELLED', 'RELEASED')
                    ), 0)
              )
            ORDER BY r.createDate DESC
            """)
    Page<WmsRequestHeader> searchAvailableOutbound(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("status") Integer status,
            @Param("state") String state,
            @Param("allocationType") String allocationType,
            @Param("activeStates") Collection<String> activeStates,
            Pageable pageable
    );

    @Query("""
            SELECT request
            FROM WmsRequestHeader request
            WHERE request.companyId = :companyId
              AND LOWER(request.type) = LOWER(:type)
              AND request.status = :status
              AND request.state = :state
              AND (
                  :keyword = '#'
                  OR LOWER(request.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(request.description) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                  SELECT allocation.id
                  FROM ItemWarehouseAllocation allocation
                  WHERE allocation.companyId = :companyId
                    AND allocation.headerId = request.id
                    AND allocation.type = :allocationType
                    AND allocation.status = 1
                    AND allocation.state IN :activeStates
                    AND allocation.remainingQuantity - GREATEST(COALESCE((
                        SELECT SUM(
                            COALESCE(picking.claimedQuantity, 0)
                            - COALESCE(picking.issuedQuantity, 0)
                        )
                        FROM WmsRequestFulfillment picking
                        WHERE picking.companyId = :companyId
                          AND picking.requestAllocationId = allocation.id
                          AND picking.documentType = 'PICKING'
                          AND picking.status = 1
                          AND picking.state NOT IN ('CANCELLED', 'RELEASED', 'ISSUED')
                    ), 0) - COALESCE((
                        SELECT SUM(issue.claimedQuantity)
                        FROM WmsRequestFulfillment issue
                        WHERE issue.companyId = :companyId
                          AND issue.requestAllocationId = allocation.id
                          AND issue.documentType = 'GI'
                          AND issue.status = 1
                          AND issue.state NOT IN ('CANCELLED', 'RELEASED', 'ISSUED')
                    ), 0), 0) > :epsilon
              )
            ORDER BY request.createDate DESC
            """)
    Slice<WmsRequestHeader> searchAvailableForPicking(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("status") Integer status,
            @Param("state") String state,
            @Param("allocationType") String allocationType,
            @Param("activeStates") Collection<String> activeStates,
            @Param("epsilon") BigDecimal epsilon,
            Pageable pageable
    );

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND LOWER(r.type) = LOWER(:type)
              AND r.status = :status
              AND r.state = :state
              AND ('#' IN :modes OR r.mode IN :modes)
              AND (
                  :keyword = '#'
                  OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(r.description) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                  SELECT line.id
                  FROM WmsRequestLine line
                  WHERE line.companyId = :companyId
                    AND line.headerId = r.id
                    AND COALESCE(line.reqQuantity, 0)
                        - COALESCE(line.executedQuantity, 0)
                        - COALESCE((
                            SELECT SUM(fulfillment.claimedQuantity)
                            FROM WmsRequestFulfillment fulfillment
                            WHERE fulfillment.companyId = :companyId
                              AND fulfillment.requestLineId = line.id
                              AND fulfillment.documentType = 'TRANSFER'
                              AND fulfillment.status = 1
                              AND fulfillment.state IN ('CLAIMED', 'PICKING', 'PICKED')
                        ), 0) > :epsilon
              )
            ORDER BY r.createDate DESC
            """)
    Page<WmsRequestHeader> searchAvailableTransfer(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("modes") Collection<String> modes,
            @Param("status") Integer status,
            @Param("state") String state,
            @Param("epsilon") BigDecimal epsilon,
            Pageable pageable
    );

}
