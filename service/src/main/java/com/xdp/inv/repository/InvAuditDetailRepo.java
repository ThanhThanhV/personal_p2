package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.dto.response.InvAuditDetailResponse;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.mobile.dto.response.ItemAuditDetailMobileResponse;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.LotMaster;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Stream;
import java.time.Instant;

@Repository
public interface InvAuditDetailRepo extends JpaRepository<InvAuditDetail, Long> {

    interface DuplicateItemStorage {
        String getAuditCode();

        String getLotCode();
    }

    /** Một batch cho các audit đang sửa số lượng; không query từng audit/dòng trong vòng lặp. */
    @Query(value = """
            SELECT MIN(a.code) AS "auditCode", MIN(l.code) AS "lotCode"
            FROM {h-schema}inv_audit_detail d
            JOIN {h-schema}inv_audit a ON a.company_id=d.company_id AND a.id=d.audit_id
            JOIN {h-schema}lot_master l ON l.company_id=d.company_id AND l.id=d.lot_id
            WHERE d.company_id=:companyId AND d.audit_id IN (:auditIds)
            GROUP BY d.audit_id,d.item_id,l.site_id,l.warehouse_id,NULLIF(l.location_id,0)
            HAVING COUNT(*)>1
            ORDER BY MIN(a.code),MIN(l.code) LIMIT 1
            """, nativeQuery = true)
    Optional<DuplicateItemStorage> findDuplicateItemStorage(@Param("companyId") Long companyId,
            @Param("auditIds") Collection<Long> auditIds);

    // Callback chi doi trang thai, khong insert lai snapshot va khong tang version qua ca JDBC va JPA.
    @Modifying
    @Query("""
            UPDATE InvAuditDetail d
            SET d.status = :status, d.modifiedDate = :modifiedDate,
                d.updateBy = :requester, d.version = COALESCE(d.version, 0) + 1
            WHERE d.companyId = :companyId AND d.auditId = :auditId
            """)
    int updateWorkflowStatus(Long companyId, Long auditId, Integer status, Instant modifiedDate, String requester);

    boolean existsByCompanyIdAndAuditId(Long companyId, Long auditId);

    List<InvAuditDetail> findByCompanyIdAndAuditIdOrderById(Long companyId, Long auditId);

    List<InvAuditDetail> findByCompanyIdAndAuditIdInOrderById(Long companyId, Collection<Long> auditIds);

    // Dung chung bo loc cho page/list/by-code; pham vi theo lo thuc te, khong theo header cu.
    /** Giai đoạn 2: fragment cũ chỉ để đối chiếu.
    String DETAIL_SELECT = """
            SELECT detail.id AS id, detail.auditId AS auditId, ia.code AS auditCode,
                   detail.itemId AS itemId, item.code AS itemCode, item.name AS itemName,
                   item.minOnHand AS minOnHand, item.maxOnHand AS maxOnHand,
                   detail.lotId AS lotId, lot.code AS lotCode,
                   lot.siteId AS siteId, site.code AS siteCode, site.name AS siteName,
                   lot.warehouseId AS warehouseId, warehouse.code AS warehouseCode, warehouse.name AS warehouseName,
                   lot.locationId AS locationId, location.code AS locationCode, location.name AS locationName,
                   detail.auditQuantity AS auditQuantity, detail.available AS available,
                   detail.discrepancy AS discrepancy, detail.reason AS reason, detail.state AS state,
                   detail.unit AS unit, detail.totalAmount AS totalAmount,
                   detail.unitCost AS unitCost, detail.status AS status
            FROM InvAuditDetail detail
            INNER JOIN InvAudit ia ON ia.id = detail.auditId AND ia.companyId = detail.companyId
            INNER JOIN Item item ON item.id = detail.itemId AND item.companyId = detail.companyId
            LEFT JOIN LotMaster lot ON lot.id = detail.lotId AND lot.companyId = detail.companyId
            LEFT JOIN Site site ON site.id = lot.siteId AND site.companyId = detail.companyId
            LEFT JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId AND warehouse.companyId = detail.companyId AND warehouse.siteId = lot.siteId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId AND location.companyId = detail.companyId AND location.warehouseId = lot.warehouseId
            WHERE detail.companyId = :companyId
            """;
     */


    /** Giai đoạn 2: fragment cũ chỉ để đối chiếu.
    String DETAIL_FILTERS = """
            AND (:#{#search.storageScope} = '#' OR (:#{#search.storageScope} = 'WAREHOUSE' AND lot.id IS NOT NULL AND lot.locationId IS NULL)
                 OR (:#{#search.storageScope} = 'LOCATION' AND lot.locationId IS NOT NULL
                     AND site.id IS NOT NULL AND warehouse.id IS NOT NULL AND location.id IS NOT NULL))
            AND ((:#{#search.siteId} > 0L AND lot.siteId = :#{#search.siteId})
                 OR (:#{#search.siteId} <= 0L AND (:#{#search.siteCode} = '#' OR site.code = :#{#search.siteCode})))
            AND ((:#{#search.warehouseId} > 0L AND lot.warehouseId = :#{#search.warehouseId})
                 OR (:#{#search.warehouseId} <= 0L AND (:#{#search.warehouseCode} = '#' OR warehouse.code = :#{#search.warehouseCode})))
            AND ((:#{#search.locationId} > 0L AND lot.locationId = :#{#search.locationId})
                 OR (:#{#search.locationId} <= 0L AND (:#{#search.locationCode} = '#' OR location.code = :#{#search.locationCode})))
            AND ((:#{#search.itemId} > 0L AND detail.itemId = :#{#search.itemId})
                 OR (:#{#search.itemId} <= 0L AND (:#{#search.itemCode} = '#' OR item.code LIKE CONCAT('%', :#{#search.itemCode}, '%'))))
            AND ((:#{#search.lotId} > 0L AND detail.lotId = :#{#search.lotId})
                 OR (:#{#search.lotId} <= 0L AND (:#{#search.lotCode} = '#' OR lot.code LIKE CONCAT('%', :#{#search.lotCode}, '%'))))
            AND (:#{#search.keyword} = '#' OR UPPER(item.code) LIKE CONCAT('%', :#{#search.keyword}, '%')
                 OR UPPER(item.name) LIKE CONCAT('%', :#{#search.keyword}, '%')
                 OR UPPER(lot.code) LIKE CONCAT('%', :#{#search.keyword}, '%'))
            AND (:#{#search.state} = '#' OR detail.state = :#{#search.state})
            AND (:#{#search.status} = -1 OR detail.status = :#{#search.status})
            """;
     */


    /** Giai đoạn 2: fragment cũ chỉ để đối chiếu.
    String DETAIL_ORDER = " ORDER BY item.code, detail.id";
     */


    /** Giai đoạn 2: query chi tiết cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query(DETAIL_SELECT + " AND detail.auditId = :auditId " + DETAIL_FILTERS + DETAIL_ORDER)
    Page<ItemAuditDetail> getBySearch(@Param("companyId") Long companyId, @Param("auditId") Long auditId,
                                    @Param("search") InvAuditDetailSearch search, Pageable pageable);
     */


    /** Giai đoạn 2: query chi tiết cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query(DETAIL_SELECT + " AND ia.code = :auditCode " + DETAIL_FILTERS + DETAIL_ORDER)
    Page<ItemAuditDetail> search(@Param("companyId") Long companyId, @Param("auditCode") String auditCode,
                               @Param("search") InvAuditDetailSearch search, Pageable pageable);
     */


    /** Giai đoạn 2: query chi tiết cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query(DETAIL_SELECT + " AND detail.auditId = :auditId " + DETAIL_FILTERS + DETAIL_ORDER)
    Stream<ItemAuditDetail> getByList(@Param("companyId") Long companyId, @Param("auditId") Long auditId,
                                    @Param("search") InvAuditDetailSearch search);
     */


    @Modifying
    @Query("delete InvAuditDetail detail where detail.companyId= :companyId and detail.state= :state and detail.id in :ids")
    int cancelAudit(Long companyId, String state, Set<Long> ids);

    // Chi doc khoa ngoai dang scalar truoc khi lay khoa audit; khong dua entity cu vao persistence context.
    @Query("SELECT DISTINCT detail.auditId FROM InvAuditDetail detail WHERE detail.companyId = :companyId AND detail.id IN :ids")
    List<Long> findAuditIdsByDetailIds(Long companyId, Set<Long> ids);


    Stream<InvAuditDetail> findByCompanyIdAndIdIn(Long companyId, Set<Long> auditId);

    List<InvAuditDetail> findByCompanyIdAndIdInAndStatus(Long companyId, Set<Long> ids, Integer status);

    @Query("select lot from LotMaster lot left join InvAuditDetail audit on lot.id = audit.lotId where " +
            "lot.companyId= :companyId and (audit.auditId is null or audit.auditId = :auditId) and lot.id in :lots and audit.lotId IS NULL ")
    List<LotMaster> getLotIdsAudit(@Param("companyId") Long companyId,
                                   @Param("auditId") Long auditId,
                                   @Param("lots") Set<Long> lots);

    /** Giai đoạn 2: query chi tiết cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
        SELECT
               detail.auditId       AS auditId,
               detail.auditQuantity AS auditQuantity,
               detail.available     AS available,
               detail.discrepancy   AS discrepancy,
               detail.id            AS id,
               item.code            AS itemCode,
               item.name            AS itemName,
               lot.code             AS lotCode,
               detail.state         AS state,
               detail.status        AS status,
               detail.totalAmount   AS totalAmount,
               detail.unit          AS unit,
               detail.unitCost      AS unitCost
          FROM InvAuditDetail detail
          INNER JOIN Item item
                  ON detail.itemId = item.id
          LEFT JOIN LotMaster lot
                 ON detail.lotId = lot.id
         WHERE detail.companyId = :companyId
           AND detail.auditId = :auditId
           AND (
                :lotCode = '#'
                OR lot.code LIKE CONCAT('%', :lotCode, '%')
           )
         ORDER BY item.code
        """)
    Stream<ItemAuditDetailMobileResponse> getByListMobile(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("lotCode") String lotCode
    );
     */


    /** Giai đoạn 2: query chi tiết cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
        SELECT detail.id              AS id,
               detail.status          AS status,
               detail.available       AS available,
               detail.totalAmount     AS totalAmount,
               lot.code               AS lotCode,
               detail.unitCost        AS unitCost,
               detail.unit            AS unit,
               item.name              AS itemName
          FROM InvAuditDetail detail
          INNER JOIN Item item
                  ON detail.itemId = item.id
          LEFT JOIN LotMaster lot
                 ON detail.lotId = lot.id
         WHERE detail.companyId = :companyId
           AND detail.auditId = :auditId
           AND (
                :lotCode = '#'
                OR lot.code LIKE CONCAT('%', :lotCode, '%')
           )
      ORDER BY item.code
        """)
    Page<ItemAuditDetailMobileResponse> getBySearchMobile(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("lotCode") String lotCode,
            Pageable pageable
    );
     */



    @Query("""
            SELECT NEW com.xdp.inv.dto.response.InvAuditDetailResponse(
                detail.id,
                detail.auditId,
                detail.itemId,
                detail.lotId,
                lot.code,
                detail.auditQuantity,
                detail.available,
                detail.reason,
                detail.state,
                detail.unit,
                detail.unitCost,
                detail.createBy,
                detail.createDate,
                detail.updateBy,
                detail.modifiedDate,
                detail.status,
                audit.code,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                detail.discrepancy,
                detail.totalAmount
            )
            FROM InvAuditDetail detail
            JOIN InvAudit audit ON audit.id = detail.auditId AND audit.companyId = detail.companyId
            LEFT JOIN LotMaster lot ON lot.id = detail.lotId AND lot.companyId = detail.companyId
            WHERE detail.companyId = :companyId
              AND (:auditId = -1 OR detail.auditId = :auditId)
              AND (:auditCode = '#' OR audit.code = :auditCode)
              AND (:state = '#' OR detail.state = :state)
              AND (:status = -1 OR detail.status = :status)
              AND (:lotId <= 0 OR detail.lotId = :lotId)
              AND (:lotId > 0 OR :lotCode = '#' OR lot.code LIKE CONCAT('%', :lotCode, '%'))
            ORDER BY detail.id
            """)
    Stream<InvAuditDetailResponse> streamCatalogCandidates(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("auditCode") String auditCode,
            @Param("state") String state,
            @Param("status") Integer status,
            @Param("lotId") Long lotId,
            @Param("lotCode") String lotCode
    );
}
