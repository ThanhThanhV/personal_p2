package com.xdp.inv.repository;

import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.model.LotMaster;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.response.LotInventoryResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface LotMasterRepo extends BaseRepo<LotMaster, Long> {

    Stream<LotMaster> findByCompanyIdAndIdInAndStatus(Long cid, Set<Long> ids, Integer status);

    @Modifying
    @Query("delete LotMaster lot where lot.companyId= :companyId and lot.invTransactionId in" +
            " (select tran.id from InvTransaction tran where tran.companyId= :companyId and tran.invHeaderId = :invHeaderId)")
    void deleteByInvHeaderId(@Param("companyId") Long companyId, @Param("invHeaderId") Long invHeaderId);

    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id in :ids")
    Stream<LotMaster> getAllLotBy(@Param("companyId") Long companyId, @Param("ids") Set<Long> ids);

    @Deprecated
    @Query("""
            SELECT
                lot.itemId AS itemId,
                item.pricingMethod AS pricingMethod,
                lot.itemCode AS itemCode,
                lot.available AS available,
                lot.warehouseId AS warehouseId,
                lot.unit AS unit,
                lot.siteId AS siteId,
                lot.transCode AS transCode,
                lot.locationId AS locationId,
                lot.locationType AS locationType,
                lot.type AS type,
                lot.unitCost AS unitCost
            FROM LotMaster lot
                INNER JOIN Item item ON lot.itemId = item.id
            WHERE lot.companyId = :companyId
              AND lot.siteId = :siteId
              AND lot.warehouseId = :warehouseId
              AND lot.status = 1
            ORDER BY lot.receiverDate DESC
            """)
    Stream<LotWarehouseStatistic> getAllLotActive(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId
    );

    @Query("""
            SELECT
                lot.itemId AS itemId,
                item.pricingMethod AS pricingMethod,
                lot.itemCode AS itemCode,
                lot.available AS available,
                lot.warehouseId AS warehouseId,
                lot.unit AS unit,
                lot.siteId AS siteId,
                lot.transCode AS transCode,
                lot.locationId AS locationId,
                lot.locationType AS locationType,
                lot.type AS type,
                lot.unitCost AS unitCost
            FROM LotMaster lot
                INNER JOIN Item item ON lot.itemId = item.id
            WHERE lot.companyId = :companyId
              AND lot.siteCode = :siteCode
              AND lot.warehouseCode = :warehouseCode
              AND lot.status = 1
            ORDER BY lot.receiverDate DESC
            """)
    Stream<LotWarehouseStatistic> getAllLotActiveByCode(
            @Param("companyId") Long companyId,
            @Param("siteCode") String siteCode,
            @Param("warehouseCode") String warehouseCode
    );

    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id = :id")
    Optional<LotMaster> getById(@Param("companyId") Long companyId, @Param("id") Long id);

    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.warehouseId= :warehouseId and lot.id in :ids")
    List<LotMaster> getByIds(@Param("companyId") Long companyId, @Param("warehouseId") Long warehouseId, @Param("ids") Set<Long> ids);

    @Query("SELECT lot FROM LotMaster lot " +
            "   WHERE lot.companyId = :companyId " +
            "       AND (-1 = :warehouseId OR lot.warehouseId= :warehouseId) " +
            "       AND (lot.id IN :ids) ")
    Stream<LotMaster> findByIds(@Param("companyId") Long companyId, @Param("warehouseId") Long warehouseId, @Param("ids") Set<Long> ids);

    @Modifying
    @Query("update LotMaster  lot set lot.available= :available, lot.status= :status where lot.companyId= :companyId and lot.id in :ids")
    public void updateAvailable(@Param("companyId") Long companyId,
                                @Param("available") Long available,
                                @Param("status") Integer status,
                                @Param("ids") Set<Long> ids);

    /**
     * Tìm tất cả lot theo invHeader
     */
    @Query("""
            SELECT
                lot.id AS id,
                lot.code AS code,
                lot.itemCode AS itemCode,
                item.name AS itemName,
                lot.itemId AS itemId,
                lot.receiverDate AS receiverDate,
                lot.siteId AS siteId,
                lot.warehouseId AS warehouseId,
                lot.expiredDate AS expiredDate,
                lot.locationId AS locationId,
                lot.locationType AS locationType,
                lot.quantity AS quantity,
                lot.available AS available,
                lot.totalAmount AS totalAmount,
                lot.unit AS unit,
                lot.unitCost AS unitCost,
                lot.status AS status
            FROM LotMaster lot
                INNER JOIN InvTransaction tran ON tran.id = lot.invTransactionId
                LEFT JOIN Item item ON item.id = lot.itemId
            WHERE lot.companyId = :companyId
              AND tran.invHeaderId = :invHeaderId
              AND ('#' = :code OR lot.code LIKE CONCAT('%', :code, '%'))
              AND ('#' = :itemCode OR lot.itemCode LIKE CONCAT('%', :itemCode, '%'))
              AND (CAST(:fromExpired AS timestamp) IS NULL OR lot.expiredDate >= :fromExpired)
              AND (CAST(:toExpired AS timestamp) IS NULL OR lot.expiredDate <= :toExpired)
              AND (-1 = :status OR lot.status = :status)
            ORDER BY lot.createDate DESC
            """)
    Page<LotMasterResponse> findAllByInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId,
            @Param("code") String code,
            @Param("itemCode") String itemCode,
            @Param("fromExpired") Instant fromExpired,
            @Param("toExpired") Instant toExpired,
            @Param("status") Integer status,
            Pageable pageable
    );

    /**
     * Tìm kiếm lot theo warehouse theo paging với bộ lọc tùy chọn
     */
    @Query(
            value = """
                    SELECT
                        lot.id AS id,
                        lot.code AS code,
                        lot.item_code AS itemCode,
                        item.name AS itemName,
                        lot.item_id AS itemId,
                        lot.receiver_date AS receiverDate,
                        lot.site_id AS siteId,
                        lot.warehouse_id AS warehouseId,
                        lot.expired_date AS expiredDate,
                        lot.location_id AS locationId,
                        lot.location_type AS locationType,
                        lot.quantity AS quantity,
                        lot.unit AS unit,
                        lot.available AS available,
                        lot.total_amount AS totalAmount,
                        lot.unit_cost AS unitCost,
                        lot.status AS status,
                        CASE
                            WHEN w.path_name IS NOT NULL THEN
                                CASE
                                    WHEN POSITION('||' IN w.path_name) > 0 THEN
                                        -- Lấy phần sau || đầu tiên, thay các || còn lại bằng ' > ', rồi nối ' > ' + w.name
                                        CONCAT(
                                            REPLACE(
                                                SUBSTRING(w.path_name FROM POSITION('||' IN w.path_name) + 2),
                                                '||',
                                                ' > '
                                            ),
                                            ' > ',
                                            w.name
                                        )
                                    ELSE
                                        -- Không có '||' -> chỉ lấy w.name (đã cắt hết phần đầu)
                                        w.name
                                END
                            ELSE
                                w.name
                        END AS locationName
                    FROM {h-schema}lot_master lot
                    LEFT JOIN {h-schema}item ON item.id = lot.item_id
                    LEFT JOIN {h-schema}warehouse w ON w.id = lot.location_id
                    WHERE lot.company_id = :cid
                      AND (-1 IN :siteIds OR lot.site_id IN :siteIds)
                      AND (-1 IN :warehouseIds OR lot.warehouse_id IN :warehouseIds)
                      AND (-1 IN :itemIds OR lot.item_id IN :itemIds)
                      AND (-1 = :locationId OR lot.location_id = :locationId)
                      AND (LOWER(lot.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                      AND (LOWER(
                            CONCAT(
                                COALESCE(lot.item_code, ''),
                                COALESCE(item.name, '')
                            )
                        ) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#'
                      )
                      AND (CAST(:fromExpired AS timestamp) IS NULL OR lot.expired_date >= :fromExpired)
                      AND (CAST(:toExpired AS timestamp) IS NULL OR lot.expired_date <= :toExpired)
                      AND (:fromUnitCost IS NULL OR :fromUnitCost = -1 OR lot.unit_cost >= :fromUnitCost)
                      AND (:toUnitCost IS NULL OR :toUnitCost = -1 OR lot.unit_cost <= :toUnitCost)
                      AND (-1 = :status OR lot.status = :status)
                      AND (EXISTS (
                            SELECT 1
                             FROM {h-schema}involve i
                             JOIN {h-schema}site s
                                 ON s.id = i.entity_id
                             WHERE i.company_id = :cid
                               AND i.entity = 'Site'
                               AND i.involve_id = :uid
                               AND i.entity_id = lot.site_id
                               AND (
                                     i.role = 'admin'
                                     OR (
                                         i.role = 'member'
                                         AND (
                                            (s.permission = 'READ_ONLY' AND (lot.create_by = :uid OR lot.create_by = 'system'))
                                            OR (s.permission = 'READ_GROUP')
                                         )
                                     )
                                   )
                            )
                      )
                    ORDER BY lot.create_date DESC
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}lot_master lot
                    LEFT JOIN {h-schema}item ON item.id = lot.item_id
                    LEFT JOIN {h-schema}warehouse w ON w.id = lot.location_id
                    WHERE lot.company_id = :cid
                      AND (-1 IN :siteIds OR lot.site_id IN :siteIds)
                      AND (-1 IN :warehouseIds OR lot.warehouse_id IN :warehouseIds)
                      AND (-1 IN :itemIds OR lot.item_id IN :itemIds)
                      AND (-1 = :locationId OR lot.location_id = :locationId)
                      AND (LOWER(lot.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                      AND (LOWER(
                            CONCAT(
                                COALESCE(lot.item_code, ''),
                                COALESCE(item.name, '')
                            )
                        ) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#'
                      )
                      AND (CAST(:fromExpired AS timestamp) IS NULL OR lot.expired_date >= :fromExpired)
                      AND (CAST(:toExpired AS timestamp) IS NULL OR lot.expired_date <= :toExpired)
                      AND (:fromUnitCost IS NULL OR :fromUnitCost = -1 OR lot.unit_cost >= :fromUnitCost)
                      AND (:toUnitCost IS NULL OR :toUnitCost = -1 OR lot.unit_cost <= :toUnitCost)
                      AND (-1 = :status OR lot.status = :status)
                      AND (EXISTS (
                            SELECT 1
                             FROM {h-schema}involve i
                             JOIN {h-schema}site s
                                 ON s.id = i.entity_id
                             WHERE i.company_id = :cid
                               AND i.entity = 'Site'
                               AND i.involve_id = :uid
                               AND i.entity_id = lot.site_id
                               AND (
                                     i.role = 'admin'
                                     OR (
                                         i.role = 'member'
                                         AND (
                                            (s.permission = 'READ_ONLY' AND (lot.create_by = :uid OR lot.create_by = 'system'))
                                            OR (s.permission = 'READ_GROUP')
                                         )
                                     )
                                   )
                            )
                      )
                    """,
            nativeQuery = true
    )
    Page<LotMasterResponse> search(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationId") Long locationId,
            @Param("lotCode") String lotCode,
            @Param("itemCode") String itemCode,
            @Param("itemIds") Set<Long> itemIds,
            @Param("fromExpired") Instant fromExpired,
            @Param("toExpired") Instant toExpired,
            @Param("fromUnitCost") BigDecimal fromUnitCost,
            @Param("toUnitCost") BigDecimal toUnitCost,
            @Param("status") Integer status,
            Pageable pageable
    );

    /**
     * Tìm tất cả lot theo invHeader với status
     */
    @Query("select lot from LotMaster lot " +
            "inner join InvTransaction tran on tran.id = lot.invTransactionId " +
            "where lot.companyId = :companyId and tran.invHeaderId = :invHeaderId " +
            "and lot.status = :status " +
            "order by lot.createDate desc")
    List<LotMaster> findAllByInvHeaderAndStatus(@Param("companyId") Long companyId,
                                                @Param("invHeaderId") Long invHeaderId,
                                                @Param("status") String status);

    /**
     * Đếm số lượng lot theo invHeader
     */
    @Query("select count(lot) from LotMaster lot " +
            "inner join InvTransaction tran on tran.id = lot.invTransactionId " +
            "where lot.companyId = :companyId and tran.invHeaderId = :invHeaderId")
    Long countByInvHeader(@Param("companyId") Long companyId, @Param("invHeaderId") Long invHeaderId);

    /**
     * Tìm tất cả item transaction với thông tin item và invHeader để tạo lot
     * Join với bảng Item và InvHeader để lấy thông tin cần thiết
     */
    @Query("""
                SELECT
                    trans.id AS id,
                    trans.code AS code,
                    trans.invHeaderId AS invHeaderId,
                    header.transCode AS transCode,
                    header.type AS type,
                    trans.itemId AS itemId,
                    item.code AS itemCode,
                    trans.siteId AS siteId,
                    trans.siteCode AS siteCode,
                    trans.warehouseId AS warehouseId,
                    trans.warehouseCode AS warehouseCode,
                    trans.locationId AS locationId,
                    trans.locationCode AS locationCode,
                    trans.locationPath AS locationPath,
                    trans.locationType AS locationType,
                    trans.quantity AS quantity,
                    trans.unit AS unit,
                    trans.unitCost AS cost,
                    trans.totalAmount AS totalAmount,
                    trans.state AS state,
                    item.name AS itemName,
                    item.description AS itemDescription,
                    item.shelfLife AS shelfLife,
                    item.unit AS itemUnit,
                    header.transDate AS transDate,
                    header.invoiceNo AS invoiceNo,
                    item.unit AS baseUnit,
                    header.code AS invHeaderCode
                FROM InvTransaction trans
                INNER JOIN Item item ON item.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                WHERE trans.companyId = :companyId
                  AND trans.invHeaderId = :invHeaderId
                  AND trans.status = 1
                  AND item.status = 1
                ORDER BY trans.createDate DESC
            """)
    List<LotMasterRequest> findItemTransactionsWithItemForLot(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId
    );

    /**
     * Tìm tất cả lot theo siteId và warehouseId
     */
    @Deprecated
    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.siteId = :siteId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND lot.status = :status " +
            " AND lot.id not in (select audit.lotId from InvAuditDetail audit where audit.auditId = :auditId) " +
            " ORDER BY lot.createDate DESC")
    List<LotMaster> findByCompanyIdAndSiteIdAndWarehouseId(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("auditId") Long auditId,
            @Param("status") Integer status);

    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.siteCode = :siteCode " +
            " AND lot.warehouseCode = :warehouseCode " +
            " AND lot.status = :status " +
            " AND lot.code not in (select audit.lotCode from InvAuditDetail audit where audit.auditId = :auditId) " +
            " ORDER BY lot.createDate DESC")
    List<LotMaster> findByCompanyIdAndSiteCodeAndWarehouseCode(
            @Param("companyId") Long companyId,
            @Param("siteCode") String siteCode,
            @Param("warehouseCode") String warehouseCode,
            @Param("auditId") Long auditId,
            @Param("status") Integer status);

    /**
     * Tìm tất cả lot audit
     */
    @Deprecated
    default List<LotMaster> findLotByAudit(Long companyId, Long siteId, Long warehouseId, Long auditId) {
        return findByCompanyIdAndSiteIdAndWarehouseId(companyId, siteId, warehouseId, auditId, ApplicationConstants.ENTITY_ACTIVE);
    }

    default List<LotMaster> findLotByAuditByCode(Long companyId, String siteCode, String warehouseCode, Long auditId) {
        return findByCompanyIdAndSiteCodeAndWarehouseCode(companyId, siteCode, warehouseCode, auditId, ApplicationConstants.ENTITY_ACTIVE);
    }

    /**
     * Tìm tất cả lot theo itemId và warehouseId
     */
    @Deprecated
    @Query("SELECT lot.id AS id,lot.unit AS unit, lot.unitCost AS unitCost, lot.code AS code, lot.available AS available " +
            " FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemId = :itemId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND (:unit = '#' or lot.unit = :unit) " +
            " AND lot.status = :status " +
            " ORDER BY lot.createDate DESC")
    List<LotBasicResponse> findByCompanyIdAndItemIdAndWarehouseId(@Param("companyId") Long companyId,
                                                                  @Param("itemId") Long itemId,
                                                                  @Param("unit") String unit,
                                                                  @Param("warehouseId") Long warehouseId,
                                                                  @Param("status") Integer status);

    @Query("SELECT lot.id AS id,lot.unit AS unit, lot.unitCost AS unitCost, lot.code AS code, lot.available AS available " +
            " FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemCode = :itemCode " +
            " AND lot.warehouseCode = :warehouseCode " +
            " AND (:unit = '#' or lot.unit = :unit) " +
            " AND lot.status = :status " +
            " ORDER BY lot.createDate DESC")
    List<LotBasicResponse> findByCompanyIdAndItemCodeAndWarehouseCode(@Param("companyId") Long companyId,
                                                                  @Param("itemCode") String itemCode,
                                                                  @Param("unit") String unit,
                                                                  @Param("warehouseCode") String warehouseCode,
                                                                  @Param("status") Integer status);

    @Query("""
                SELECT
                    lot.id AS id,
                    lot.unit AS unit,
                    lot.unitCost AS unitCost,
                    lot.code AS code,
                    lot.available AS available
                FROM LotMaster lot
                WHERE lot.companyId = :companyId
                  AND lot.itemId = :itemId
                  AND (-1 = :warehouseId OR lot.warehouseId = :warehouseId)
                  AND lot.locationId = :locationId
                  AND (:unit = '#' OR lot.unit = :unit)
                  AND lot.status = :status
                ORDER BY lot.createDate DESC
            """)
    Stream<LotBasicResponse> getLotsByTransaction(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("unit") String unit,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("status") Integer status
    );

    /**
     * Tìm tất cả lot khả dụng cho phân bổ
     */
    @Deprecated
    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemId = :itemId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND (-1 = :siteId OR lot.siteId = :siteId) " +
            " AND lot.unit = :unit " +
            " AND lot.status = :status " +
            " AND lot.available > 0 " +
            " ORDER BY lot.receiverDate ASC")
    List<LotMaster> findAvailableLotsForAllocation(@Param("companyId") Long companyId,
                                                   @Param("itemId") Long itemId,
                                                   @Param("unit") String unit,
                                                   @Param("warehouseId") Long warehouseId,
                                                   @Param("siteId") Long siteId,
                                                   @Param("status") Integer status);

    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemCode = :itemCode " +
            " AND lot.warehouseCode = :warehouseCode " +
            " AND ('#' = :siteCode OR lot.siteCode = :siteCode) " +
            " AND lot.unit = :unit " +
            " AND lot.status = :status " +
            " AND lot.available > 0 " +
            " ORDER BY lot.receiverDate ASC")
    List<LotMaster> findAvailableLotsForAllocationByCode(@Param("companyId") Long companyId,
                                                   @Param("itemCode") String itemCode,
                                                   @Param("unit") String unit,
                                                   @Param("warehouseCode") String warehouseCode,
                                                   @Param("siteCode") String siteCode,
                                                   @Param("status") Integer status);

    /**
     * Tìm tất cả lot khả dụng cho phân bổ theo FEFO (expiredDate ASC)
     */
    @Deprecated
    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemId = :itemId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND (-1 = :siteId OR lot.siteId = :siteId) " +
            " AND lot.status = :status and lot.unit = :unit " +
            " AND lot.available > 0 " +
            " ORDER BY lot.expiredDate ASC")
    List<LotMaster> findAvailableLotsForAllocationFefo(@Param("companyId") Long companyId,
                                                       @Param("itemId") Long itemId,
                                                       @Param("unit") String unit,
                                                       @Param("warehouseId") Long warehouseId,
                                                       @Param("siteId") Long siteId,
                                                       @Param("status") Integer status);

    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemCode = :itemCode " +
            " AND lot.warehouseCode = :warehouseCode " +
            " AND ('#' = :siteCode OR lot.siteCode = :siteCode) " +
            " AND lot.status = :status and lot.unit = :unit " +
            " AND lot.available > 0 " +
            " ORDER BY lot.expiredDate ASC")
    List<LotMaster> findAvailableLotsForAllocationFefoByCode(@Param("companyId") Long companyId,
                                                       @Param("itemCode") String itemCode,
                                                       @Param("unit") String unit,
                                                       @Param("warehouseCode") String warehouseCode,
                                                       @Param("siteCode") String siteCode,
                                                       @Param("status") Integer status);

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :cid
                AND (-1 IN (:lotIds) OR lot.id IN :lotIds)
                AND (lot.itemId IN :itemIds)
                AND (lot.warehouseId IN :warehouseIds)
                AND (lot.siteId IN :siteIds)
                AND (lot.status = 1)
                AND (lot.available > 0)
            ORDER BY lot.createDate ASC
            """)
    Stream<LotMaster> findDataBy(
            @Param("cid") Long cid,
            @Param("lotIds") Set<Long> lotIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
                AND (-1L IN :lotIds OR lot.id IN :lotIds)
                AND (lot.itemId IN :itemIds)
                AND (lot.warehouseId IN :warehouseIds)
                AND (lot.siteId IN :siteIds)
                AND (lot.status = :status)
                AND (lot.available > 0)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
                AND (-1L IN :lotIds OR lot.id IN :lotIds)
                AND (-1 = :status OR lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("status") Integer status
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            LEFT JOIN Item i ON i.id = lot.itemId
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (-1 IN :invTransactionIds OR lot.invTransactionId IN :invTransactionIds)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            WHERE lot.companyId = :cid
                AND (lot.itemId IN :itemIds)
                AND (lot.warehouseId IN :warehouseIds)
                AND (lot.siteId IN :siteIds)
                AND (-1 = :status OR lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("cid") Long cid,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, ivt.refId, lot.index,
                    lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            JOIN InvTransaction ivt ON ivt.id = lot.invTransactionId
            LEFT JOIN Item i ON i.id = lot.itemId
            WHERE lot.companyId = :cid
                AND (-1 IN :refIds OR ivt.refId IN :refIds)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterByRefIds(
            @Param("cid") Long cid,
            @Param("refIds") Set<Long> refIds
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, ivt.refId, lot.index,
                    lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
                FROM LotMaster lot
                JOIN InvTransaction ivt ON ivt.lotId = lot.id
                WHERE lot.companyId = :cid
                  AND EXISTS (
                      SELECT 1
                      FROM InvTransaction iv
                      WHERE ivt.lotId = lot.id
                        AND iv.refHeaderCode IN (:refHeaderCodes)
                  )
                ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterByRefHeaderCodes(
            @Param("cid") Long cid,
            @Param("refHeaderCodes") Set<String> refHeaderCodes
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, ivh.code, lot.invTransactionId, lot.index,
                    lot.itemId, lot.itemCode, i.name, i.accountId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            LEFT JOIN Item i ON i.id = lot.itemId
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (lot.id = :id)
            """)
    Optional<LotMasterDTO> findById(@Param("cid") Long cid, @Param("id") Long id);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, ivh.code, lot.invTransactionId, lot.index,
                    lot.itemId, lot.itemCode, i.name, i.accountId, lot.siteId, lot.warehouseId, lot.receiverDate, lot.expiredDate,
                    lot.locationId, lot.locationType, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            LEFT JOIN Item i ON i.id = lot.itemId
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (
                    LOWER(
                        CONCAT(
                            COALESCE(lot.code, ''),
                            COALESCE(lot.itemCode, '')
                        )
                    )
                    LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                )
                AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
                AND (-1 IN :lotIds OR lot.id IN :lotIds)
                AND (-1 IN :siteIds OR lot.siteId IN :siteIds)
                AND (-1 IN :warehouseIds OR lot.warehouseId IN :warehouseIds)
                AND (-1 IN :itemIds OR lot.itemId IN :itemIds)
                AND (-1 IN :locationIds OR lot.locationId IN :locationIds)
                AND (lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Page<LotMasterDTO> searchExtra(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("lotIds") Set<Long> lotIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query(value = """
            WITH filtered_transaction AS (
                SELECT
                    id,
                    ref_id,
                    inv_header_id,
                    site_id,
                    site_code,
                    warehouse_id,
                    warehouse_code,
                    item_id,
                    item_code,
                    ref_header_code,
                    lot_id,
                    lot_code
                FROM scm_inv_service.inv_transaction
                WHERE company_id = :cid
                  AND ref_header_code IN (:refHeaderCodes)
            ),
                        
            gr_header AS (
                SELECT id, code, company_id
                FROM scm_inv_service.inv_header
                WHERE company_id = :cid
                  AND application = 'scm-po-service'
            ),
                        
            lot_ids AS (
                SELECT DISTINCT lot_id
                FROM filtered_transaction
                WHERE lot_id IS NOT NULL
            ),
                        
            lot_summary AS (
                SELECT
                    lh.lot_master_id,
                        
                    -- GR
                    SUM(CASE WHEN lh.action = 'GR' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS gr_quantity,
                    -- GI
                    SUM(CASE WHEN lh.action = 'GI' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS gi_quantity,
                    -- MERGE
                    SUM(CASE WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS merge_in,
                    SUM(CASE WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS merge_out,
                    -- SPLIT
                    SUM(CASE WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS split_in,
                    SUM(CASE WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS split_out,
                    -- ADJUST
                    SUM(CASE WHEN lh.action = 'ADJ-IN' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS adjust_in,
                    SUM(CASE WHEN lh.action = 'ADJ-OUT' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS adjust_out,
                    -- TRANSFER
                    SUM(CASE WHEN lh.action = 'TRN' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS transfer_in,
                    SUM(CASE WHEN lh.action = 'TRN' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS transfer_out
                        
                FROM scm_inv_service.lot_history lh
                JOIN lot_ids li
                    ON li.lot_id = lh.lot_master_id
                GROUP BY lh.lot_master_id
            )
                        
            SELECT
                it.ref_id           AS transactionId,
                it.site_id          AS siteId,
                it.site_code        AS siteCode,
                it.warehouse_id     AS warehouseId,
                it.warehouse_code   AS warehouseCode,
                it.item_id          AS itemId,
                it.item_code        AS itemCode,
                        
                gh.id               AS headerId,
                gh.code             AS headerCode,
                gh.company_id       AS companyId,
                        
                it.lot_id           AS lotId,
                it.lot_code         AS lotCode,
                lm.unit             AS unit,
                lm.quantity         AS initQuantity,
                lm.available        AS availableQuantity,
                        
                COALESCE(ls.gr_quantity, 0)     AS grQuantity,
                COALESCE(ls.gi_quantity, 0)     AS giQuantity,
                COALESCE(ls.merge_in, 0)        AS mergeIn,
                COALESCE(ls.merge_out, 0)       AS mergeOut,
                COALESCE(ls.split_in, 0)        AS splitIn,
                COALESCE(ls.split_out, 0)       AS splitOut,
                COALESCE(ls.adjust_in, 0)       AS adjustIn,
                COALESCE(ls.adjust_out, 0)      AS adjustOut,
                COALESCE(ls.transfer_in, 0)     AS transferIn,
                COALESCE(ls.transfer_out, 0)    AS transferOut
                        
            FROM filtered_transaction it
            JOIN gr_header gh ON gh.code = it.ref_header_code
            LEFT JOIN scm_inv_service.lot_master lm ON lm.id = it.lot_id
            LEFT JOIN lot_summary ls ON ls.lot_master_id = it.lot_id;
            """, nativeQuery = true)
    Stream<LotInventoryResponse> getLotInventory(
            @Param("cid") Long cid,
            @Param("refHeaderCodes") Set<String> refHeaderCodes
    );

    List<LotMaster> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<LotMaster> findByCompanyId(Long companyId);

    @Query(value = """
            SELECT 
                lm.site_id AS siteId,
                s.name AS siteName,
                lm.warehouse_id AS warehouseId,
                w.name AS warehouseName,
                lm.item_code AS itemCode,
                i.name AS itemName,
                CASE 
                    WHEN (CURRENT_DATE - lm.receiver_date::date) <= 30 THEN 'Tồn 1 – 30'
                    WHEN (CURRENT_DATE - lm.receiver_date::date) <= 60 THEN 'Tồn 31 – 60'
                    WHEN (CURRENT_DATE - lm.receiver_date::date) <= 90 THEN 'Tồn 61 – 90'
                    ELSE 'Tồn > 90'
                END AS inventoryAgeGroup,
                SUM(lm.available) AS totalAvailable
            FROM scm_inv_service.lot_master lm
            INNER JOIN scm_inv_service.site s 
                ON s.id = lm.site_id AND s.company_id = :companyId
            INNER JOIN scm_inv_service.warehouse w 
                ON w.id = lm.warehouse_id AND w.company_id = :companyId
            INNER JOIN scm_inv_service.item i 
                ON i.id = lm.item_id AND i.company_id = :companyId
            WHERE lm.company_id = :companyId
            GROUP BY 
                lm.site_id, s.name,
                lm.warehouse_id, w.name,
                lm.item_code, i.name,
                inventoryAgeGroup
            """, nativeQuery = true)
    List<Object[]> findInventoryByAgeGroup(@Param("companyId") Long companyId);
}
