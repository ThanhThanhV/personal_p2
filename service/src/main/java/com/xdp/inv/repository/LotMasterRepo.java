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

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.siteId IN :siteIds
              AND lot.warehouseId IN :warehouseIds
              AND lot.itemId IN :itemIds
            """)
    Stream<LotMaster> streamPickingLots(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    Optional<LotMaster> findByCompanyIdAndLotBindingId(Long companyId, Long lotBindingId);

    Optional<LotMaster> findByCompanyIdAndLotCatalogId(Long companyId, Long lotCatalogId);

    Stream<LotMaster> findByCompanyIdAndIdInAndStatus(Long cid, Set<Long> ids, Integer status);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId,
                    lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code,
                    location.code,
                    lot.locationType, item.code,
                    lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status, lot.manufacturedAt
            )
            FROM LotMaster lot
            JOIN Item item ON item.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            WHERE lot.companyId = :companyId
              AND lot.id IN :lotIds
              AND (:status = -1 OR lot.status = :status)
            """)
    Stream<LotMasterDTO> getLotMasterDTOsByIds(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                lot.invTransactionId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.id IN :lotIds
              AND (:status = -1 OR lot.status = :status)
            """)
    Stream<LotMasterDTO> getLotMasterDTOsByIds(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("status") Integer status
    );

    Stream<LotMaster> findByCompanyIdAndItemIdInAndSiteIdInAndWarehouseIdInAndStatus(
            Long cid, Set<Long> itemIds, Set<Long> siteIds, Set<Long> warehouseIds, Integer status
    );

    Stream<LotMaster> findByCompanyIdAndItemIdInAndSiteIdInAndWarehouseIdInAndLocationIdInAndStatus(
            Long cid, Set<Long> itemIds, Set<Long> siteIds, Set<Long> warehouseIds,
            Set<Long> locationIds, Integer status
    );

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.itemId = :itemId
              AND lot.siteId = :siteId
              AND lot.warehouseId = :warehouseId
              AND (((:locationId IS NULL OR :locationId = 0) AND (lot.locationId IS NULL OR lot.locationId = 0))
                   OR (lot.locationId = :locationId))
              AND lot.code = :lotCode
            """)
    Optional<LotMaster> findTransferTargetByCode(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("lotCode") String lotCode
    );

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.itemId = :itemId
              AND lot.siteId = :siteId
              AND lot.warehouseId = :warehouseId
              AND (((:locationId IS NULL OR :locationId = 0) AND (lot.locationId IS NULL OR lot.locationId = 0))
                   OR (lot.locationId = :locationId))
              AND lot.id = :lotId
            """)
    Optional<LotMaster> findTransferTargetById(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("lotId") Long lotId
    );

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.itemId = :itemId
              AND lot.siteId = :siteId
              AND lot.warehouseId = :warehouseId
              AND (((:locationId IS NULL OR :locationId = 0) AND (lot.locationId IS NULL OR lot.locationId = 0))
                   OR (lot.locationId = :locationId))
            ORDER BY lot.createDate ASC, lot.id ASC
            """)
    List<LotMaster> findTransferTargetsByPlace(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            Pageable pageable
    );

    Optional<LotMaster> findByCompanyIdAndCode(Long companyId, String code);

    Stream<LotMaster> findByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    Stream<LotMaster> findByCompanyIdAndIdIn(Long companyId, Set<Long> codes);

    List<LotMaster> findAllByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    @Modifying
    @Query("delete LotMaster lot where lot.companyId= :companyId and lot.invTransactionId in" +
            " (select tran.id from InvTransaction tran where tran.companyId= :companyId and tran.invHeaderId = :invHeaderId)")
    void deleteByInvHeaderId(@Param("companyId") Long companyId, @Param("invHeaderId") Long invHeaderId);

    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id in :ids")
    Stream<LotMaster> getAllLotBy(@Param("companyId") Long companyId, @Param("ids") Set<Long> ids);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Deprecated
    @Query("""
            SELECT
                item.pricingMethod AS pricingMethod,
                lot.itemId AS itemId,
                item.code AS itemCode,
                lot.siteId AS siteId,
                lot.warehouseId AS warehouseId,
                lot.locationId AS locationId,
                location.pathCode AS locationPath,
                lot.available AS available,
                warehouse.code AS warehouseCode,
                lot.unit AS unit,
                site.code AS siteCode,
                lot.transType AS transType,
                location.code AS locationCode,
                lot.locationType AS locationType,
                lot.type AS type,
                lot.unitCost AS unitCost
            FROM LotMaster lot
                INNER JOIN Item item ON lot.itemId = item.id AND item.companyId = lot.companyId
                INNER JOIN Site site ON lot.siteId = site.id AND site.companyId = lot.companyId
                INNER JOIN Warehouse warehouse ON lot.warehouseId = warehouse.id AND warehouse.companyId = lot.companyId
                LEFT JOIN WarehouseLocation location ON lot.locationId = location.id AND location.companyId = lot.companyId
            WHERE lot.companyId = :companyId
              AND site.code = :siteCode
              AND warehouse.code = :warehouseCode
              AND lot.status = 1
            ORDER BY lot.receiverDate DESC
            """)
    Stream<LotWarehouseStatistic> getAllLotActive(
            @Param("companyId") Long companyId,
            @Param("siteCode") String siteCode,
            @Param("warehouseCode") String warehouseCode
    );
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT
                lot.itemId AS itemId,
                item.code AS itemCode,
                lot.siteId AS siteId,
                lot.warehouseId AS warehouseId,
                lot.locationId AS locationId,
                location.pathCode AS locationPath,
                item.pricingMethod AS pricingMethod,
                lot.available AS available,
                warehouse.code AS warehouseCode,
                lot.unit AS unit,
                site.code AS siteCode,
                lot.transType AS transType,
                location.code AS locationCode,
                lot.locationType AS locationType,
                lot.type AS type,
                lot.unitCost AS unitCost
            FROM LotMaster lot
                INNER JOIN Item item ON lot.itemId = item.id AND item.companyId = lot.companyId
                INNER JOIN Site site ON lot.siteId = site.id AND site.companyId = lot.companyId
                INNER JOIN Warehouse warehouse ON lot.warehouseId = warehouse.id AND warehouse.companyId = lot.companyId
                LEFT JOIN WarehouseLocation location ON lot.locationId = location.id AND location.companyId = lot.companyId
            WHERE lot.companyId = :companyId
              AND site.code = :siteCode
              AND warehouse.code = :warehouseCode
              AND lot.status = 1
            ORDER BY lot.receiverDate DESC
            """)
    Stream<LotWarehouseStatistic> getAllLotActiveByCode(
            @Param("companyId") Long companyId,
            @Param("siteCode") String siteCode,
            @Param("warehouseCode") String warehouseCode
    );
     */


    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id = :id")
    Optional<LotMaster> getById(@Param("companyId") Long companyId, @Param("id") Long id);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("select lot from LotMaster lot join Warehouse warehouse on warehouse.id = lot.warehouseId where lot.companyId = :companyId and warehouse.code = :warehouseCode and lot.id in :ids")
    List<LotMaster> getByIds(@Param("companyId") Long companyId, @Param("warehouseCode") String warehouseCode, @Param("ids") Set<Long> ids);
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("SELECT lot FROM LotMaster lot JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId " +
            "   WHERE lot.companyId = :companyId " +
            "       AND ('#' = :warehouseCode OR warehouse.code = :warehouseCode) " +
            "       AND (lot.id IN :ids) ")
    Stream<LotMaster> findByIds(@Param("companyId") Long companyId,
                                @Param("warehouseCode") String warehouseCode,
                                @Param("ids") Set<Long> ids);
     */


    @Modifying
    @Query("update LotMaster  lot set lot.available= :available, lot.status= :status where lot.companyId= :companyId and lot.id in :ids")
    public void updateAvailable(@Param("companyId") Long companyId,
                                @Param("available") Long available,
                                @Param("status") Integer status,
                                @Param("ids") Set<Long> ids);

    /**
     * Tìm tất cả lot theo invHeader
     */
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT
                lot.id AS id,
                lot.code AS code,
                lot.itemId AS itemId,
                lot.siteId AS siteId,
                lot.warehouseId AS warehouseId,
                lot.locationId AS locationId,
                item.code AS itemCode,
                item.name AS itemName,
                lot.receiverDate AS receiverDate,
                site.code AS siteCode,
                site.name AS siteName,
                warehouse.code AS warehouseCode,
                warehouse.name AS warehouseName,
                lot.expiredDate AS expiredDate,
                location.code AS locationCode,
                location.name AS locationName,
                lot.locationType AS locationType,
                lot.quantity AS quantity,
                lot.available AS available,
                lot.totalAmount AS totalAmount,
                lot.unit AS unit,
                lot.unitCost AS unitCost,
                lot.status AS status
            FROM LotMaster lot
                INNER JOIN InvTransaction tran ON tran.id = lot.invTransactionId
                LEFT JOIN Item item ON item.id = lot.itemId AND item.companyId = lot.companyId
                LEFT JOIN Site site ON site.id = lot.siteId AND site.companyId = lot.companyId
                LEFT JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId AND warehouse.companyId = lot.companyId AND warehouse.siteId = lot.siteId
                LEFT JOIN WarehouseLocation location ON location.id = lot.locationId AND location.companyId = lot.companyId AND location.warehouseId = lot.warehouseId
            WHERE lot.companyId = :companyId
              AND tran.invHeaderId = :invHeaderId
              AND ('#' = :code OR lot.code LIKE CONCAT('%', :code, '%'))
              AND ('#' = :itemCode OR item.code LIKE CONCAT('%', :itemCode, '%'))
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
     */


    /**
     * Tìm kiếm lot theo warehouse theo paging với bộ lọc tùy chọn
     */
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query(
            value = """
                    SELECT
                        lot.id AS id,
                        lot.code AS code,
                        lot.item_id AS itemId,
                        lot.site_id AS siteId,
                        lot.warehouse_id AS warehouseId,
                        lot.location_id AS locationId,
                        item.code AS itemCode,
                        item.name AS itemName,
                        lot.receiver_date AS receiverDate,
                        site.code AS siteCode,
                        site.name AS siteName,
                        warehouse.code AS warehouseCode,
                        warehouse.name AS warehouseName,
                        lot.expired_date AS expiredDate,
                        wl.code AS locationCode,
                        lot.location_type AS locationType,
                        lot.quantity AS quantity,
                        lot.unit AS unit,
                        lot.available AS available,
                        lot.total_amount AS totalAmount,
                        lot.unit_cost AS unitCost,
                        lot.status AS status,
                        CASE
                            WHEN wl.path_name IS NOT NULL THEN
                                REPLACE(wl.path_name, '||', ' > ')
                            ELSE
                                wl.name
                        END AS locationName
                    FROM {h-schema}lot_master lot
                    LEFT JOIN {h-schema}item ON item.id = lot.item_id AND item.company_id = lot.company_id
                    LEFT JOIN {h-schema}site site ON site.id = lot.site_id AND site.company_id = lot.company_id
                    LEFT JOIN {h-schema}warehouse warehouse ON warehouse.id = lot.warehouse_id AND warehouse.company_id = lot.company_id AND warehouse.site_id = lot.site_id
                    LEFT JOIN {h-schema}warehouse_location wl ON wl.id = lot.location_id AND wl.company_id = lot.company_id AND wl.warehouse_id = lot.warehouse_id
                    WHERE lot.company_id = :cid
                        AND (
                            LOWER(
                                 CONCAT(
                                     COALESCE(lot.code, ''),
                                     COALESCE(item.code, ''),
                                     COALESCE(item.name, ''),
                                     COALESCE(site.code, ''),
                                     COALESCE(site.name, ''),
                                     COALESCE(warehouse.code, ''),
                                     COALESCE(warehouse.name, ''),
                                     COALESCE(wl.code, ''),
                                     COALESCE(wl.name, '')
                                 )
                            )
                            LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                        )
                        AND ('#' IN :siteCodes OR site.code IN :siteCodes)
                        AND ('#' IN :warehouseCodes OR warehouse.code IN :warehouseCodes)
                        AND ('#' IN :itemCodes OR item.code IN :itemCodes)
                        AND ('#' = :locationCode OR wl.code = :locationCode)
                        AND (-1 IN :siteIds OR lot.site_id IN :siteIds)
                        AND (-1 IN :warehouseIds OR lot.warehouse_id IN :warehouseIds)
                        AND (LOWER(lot.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                        AND (LOWER(
                            CONCAT(
                                COALESCE(item.code, ''),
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
                                 ON s.id = i.entity_id AND s.company_id = i.company_id
                             WHERE i.company_id = :cid
                               AND i.entity = 'Site'
                               AND i.involve_id = :uid
                               AND s.id = lot.site_id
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
                        ORDER BY lot.create_date DESC, lot.id DESC
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}lot_master lot
                    LEFT JOIN {h-schema}item ON item.id = lot.item_id AND item.company_id = lot.company_id
                    LEFT JOIN {h-schema}site site ON site.id = lot.site_id AND site.company_id = lot.company_id
                    LEFT JOIN {h-schema}warehouse warehouse ON warehouse.id = lot.warehouse_id AND warehouse.company_id = lot.company_id AND warehouse.site_id = lot.site_id
                    LEFT JOIN {h-schema}warehouse_location wl ON wl.id = lot.location_id AND wl.company_id = lot.company_id AND wl.warehouse_id = lot.warehouse_id
                    WHERE lot.company_id = :cid
                      AND (
                          LOWER(
                                CONCAT(
                                    COALESCE(lot.code, ''),
                                    COALESCE(item.code, ''),
                                    COALESCE(item.name, ''),
                                    COALESCE(site.code, ''),
                                    COALESCE(site.name, ''),
                                    COALESCE(warehouse.code, ''),
                                    COALESCE(warehouse.name, ''),
                                    COALESCE(wl.code, ''),
                                    COALESCE(wl.name, '')
                                )
                          )
                          LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                      )
                      AND ('#' IN :siteCodes OR site.code IN :siteCodes)
                      AND ('#' IN :warehouseCodes OR warehouse.code IN :warehouseCodes)
                      AND ('#' IN :itemCodes OR item.code IN :itemCodes)
                      AND ('#' = :locationCode OR wl.code = :locationCode)
                      AND (-1 IN :siteIds OR lot.site_id IN :siteIds)
                      AND (-1 IN :warehouseIds OR lot.warehouse_id IN :warehouseIds)
                      AND (LOWER(lot.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                      AND (LOWER(
                            CONCAT(
                                COALESCE(item.code, ''),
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
                                 ON s.id = i.entity_id AND s.company_id = i.company_id
                             WHERE i.company_id = :cid
                               AND i.entity = 'Site'
                               AND i.involve_id = :uid
                               AND s.id = lot.site_id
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
            @Param("keyword") String keyword,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("locationCode") String locationCode,
            @Param("lotCode") String lotCode,
            @Param("itemCode") String itemCode,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("fromExpired") Instant fromExpired,
            @Param("toExpired") Instant toExpired,
            @Param("fromUnitCost") BigDecimal fromUnitCost,
            @Param("toUnitCost") BigDecimal toUnitCost,
            @Param("status") Integer status,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            Pageable pageable
    );
     */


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
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT
                    trans.id AS id,
                    trans.code AS code,
                    trans.invHeaderId AS invHeaderId,
                    trans.itemId AS itemId,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.locationId AS locationId,
                    header.transCode AS transCode,
                    header.type AS type,
                    item.code AS itemCode,
                    site.code AS siteCode,
                    warehouse.code AS warehouseCode,
                    location.code AS locationCode,
                    trans.locationPath AS locationPath,
                    trans.locationType AS locationType,
                    trans.quantity AS quantity,
                    trans.unit AS unit,
                    trans.unitCost AS cost,
                    trans.totalAmount AS totalAmount,
                    trans.state AS state,
                    trans.manufacturedAt AS manufacturedAt,
                    trans.expiredAt AS expiredAt,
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
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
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
     */


    /**
     * Tìm tất cả lot theo siteCode và warehouseCode
     */
    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.siteId = :siteId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND lot.status = :status " +
            " AND lot.id NOT IN (SELECT audit.lotId FROM InvAuditDetail audit WHERE audit.auditId = :auditId) " +
            " ORDER BY lot.createDate DESC")
    List<LotMaster> findByCompanyIdAndSiteIdAndWarehouseId(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("auditId") Long auditId,
            @Param("status") Integer status);

    default List<LotMaster> findLotByAuditByIds(Long companyId, Long siteId, Long warehouseId, Long auditId) {
        return findByCompanyIdAndSiteIdAndWarehouseId(
                companyId, siteId, warehouseId, auditId, ApplicationConstants.ENTITY_ACTIVE);
    }

    /** Null location la pham vi kho cua phieu cu; co location chi lay dung bucket vi tri. */
    @Query("""
            SELECT lot FROM LotMaster lot
            WHERE lot.companyId = :companyId AND lot.siteId = :siteId AND lot.warehouseId = :warehouseId
              AND (:locationId IS NULL OR lot.locationId = :locationId)
              AND lot.status = 1
              AND NOT EXISTS (SELECT 1 FROM InvAuditDetail d
                  WHERE d.companyId = :companyId AND d.auditId = :auditId AND d.lotId = lot.id)
            ORDER BY lot.id
            """)
    List<LotMaster> findLotByAuditByIds(Long companyId, Long siteId, Long warehouseId, Long locationId, Long auditId);

    /**
     * Tìm tất cả lot theo itemCode và warehouseCode
     */
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Deprecated
    @Query("SELECT lot.id AS id,lot.unit AS unit, lot.unitCost AS unitCost, lot.code AS code, lot.available AS available " +
            " FROM LotMaster lot JOIN Item item ON item.id = lot.itemId JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId " +
            " WHERE lot.companyId = :companyId " +
            " AND item.code = :itemCode " +
            " AND warehouse.code = :warehouseCode " +
            " AND (:unit = '#' or lot.unit = :unit) " +
            " AND lot.status = :status " +
            " ORDER BY lot.createDate DESC")
    List<LotBasicResponse> findByCompanyIdAnditemCodeAndwarehouseCode(@Param("companyId") Long companyId,
                                                                      @Param("itemCode") String itemCode,
                                                                      @Param("unit") String unit,
                                                                      @Param("warehouseCode") String warehouseCode,
                                                                      @Param("status") Integer status);
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("SELECT lot.id AS id,lot.unit AS unit, lot.unitCost AS unitCost, lot.code AS code, lot.available AS available " +
            " FROM LotMaster lot JOIN Item item ON item.id = lot.itemId JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId " +
            " WHERE lot.companyId = :companyId " +
            " AND item.code = :itemCode " +
            " AND warehouse.code = :warehouseCode " +
            " AND (:unit = '#' or lot.unit = :unit) " +
            " AND lot.status = :status " +
            " ORDER BY lot.createDate DESC")
    List<LotBasicResponse> findByCompanyIdAndItemCodeAndWarehouseCode(@Param("companyId") Long companyId,
                                                                      @Param("itemCode") String itemCode,
                                                                      @Param("unit") String unit,
                                                                      @Param("warehouseCode") String warehouseCode,
                                                                      @Param("status") Integer status);
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT
                    lot.id AS id,
                    lot.unit AS unit,
                    lot.unitCost AS unitCost,
                    lot.code AS code,
                    lot.available AS available
                FROM LotMaster lot
                JOIN Item item ON item.id = lot.itemId
                JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
                JOIN WarehouseLocation location ON location.id = lot.locationId
                WHERE lot.companyId = :companyId
                  AND item.code = :itemCode
                  AND ('#' = :warehouseCode OR warehouse.code = :warehouseCode)
                  AND location.code = :locationCode
                  AND (:unit = '#' OR lot.unit = :unit)
                  AND lot.status = :status
                ORDER BY lot.createDate DESC
            """)
    Stream<LotBasicResponse> getLotsByTransaction(
            @Param("companyId") Long companyId,
            @Param("itemCode") String itemCode,
            @Param("unit") String unit,
            @Param("warehouseCode") String warehouseCode,
            @Param("locationCode") String locationCode,
            @Param("status") Integer status
    );
     */


    /**
     * Tìm tất cả lot khả dụng cho phân bổ
     */
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Deprecated
    @Query("SELECT lot FROM LotMaster lot JOIN Item item ON item.id = lot.itemId JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId JOIN Site site ON site.id = lot.siteId " +
            " WHERE lot.companyId = :companyId " +
            " AND item.code = :itemCode " +
            " AND warehouse.code = :warehouseCode " +
            " AND site.code = :siteCode " +
            " AND lot.unit = :unit " +
            " AND lot.status = :status " +
            " AND lot.available > 0 " +
            " ORDER BY lot.receiverDate ASC")
    List<LotMaster> findAvailableLotsForAllocation(@Param("companyId") Long companyId,
                                                   @Param("itemCode") String itemCode,
                                                   @Param("unit") String unit,
                                                   @Param("warehouseCode") String warehouseCode,
                                                   @Param("siteCode") String siteCode,
                                                   @Param("status") Integer status);
     */


    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemId = :itemId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND lot.siteId = :siteId " +
            " AND lot.unit = :unit " +
            " AND lot.status = :status " +
            " AND lot.available > 0 " +
            " ORDER BY lot.receiverDate ASC")
    List<LotMaster> findAvailableLotsForAllocationByIds(@Param("companyId") Long companyId,
                                                         @Param("itemId") Long itemId,
                                                         @Param("unit") String unit,
                                                         @Param("warehouseId") Long warehouseId,
                                                         @Param("siteId") Long siteId,
                                                         @Param("status") Integer status);

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.itemId = :itemId
              AND lot.warehouseId = :warehouseId
              AND lot.siteId = :siteId
              AND (
                    ((:locationId IS NULL OR :locationId = 0)
                        AND (lot.locationId IS NULL OR lot.locationId = 0))
                    OR ((:locationId IS NOT NULL AND :locationId <> 0)
                        AND lot.locationId = :locationId)
              )
              AND lot.unit = :unit
              AND lot.status = :status
              AND lot.available > 0
            """)
    List<LotMaster> findAvailableLotsForTransferV2(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("unit") String unit,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("status") Integer status
    );

    /** Quyền đọc giống search: admin, member READ_GROUP hoặc chủ lô/system READ_ONLY. */
    /** Giai đoạn 2: bản cũ đọc quyền/danh mục Kho, giữ để đối chiếu.
    @Query(value = """
            SELECT lot.id FROM {h-schema}lot_master lot
            WHERE lot.company_id = :cid AND lot.id IN (:ids)
              AND EXISTS (
                  SELECT 1 FROM {h-schema}involve i
                  JOIN {h-schema}site s ON s.id = i.entity_id AND s.company_id = :cid
                  WHERE i.company_id = :cid AND i.entity = 'Site'
                    AND i.involve_id = :uid AND s.id = lot.site_id
                    AND (i.role = 'admin' OR (i.role = 'member'
                        AND (s.permission = 'READ_GROUP' OR (s.permission = 'READ_ONLY'
                            AND (lot.create_by = :uid OR lot.create_by = 'system')))))
              )
            """, nativeQuery = true)
    Set<Long> findReadableTransferLotIds(@Param("cid") Long cid, @Param("uid") String uid,
                                        @Param("ids") Set<Long> ids);
     */


    /** Đọc các lô khả dụng cho một chunk nguồn TRANSFER, không khóa repository. */
    /** Giai đoạn 2: bản cũ đọc quyền/danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT lot
            FROM LotMaster lot
            JOIN Site site ON site.id = lot.siteId
            WHERE lot.companyId = :companyId
              AND lot.itemId IN :itemIds
              AND lot.siteId IN :siteIds
              AND lot.warehouseId IN :warehouseIds
              AND lot.status = :status
              AND lot.available > 0
              AND (
                    (COALESCE(site.isLocation, FALSE) = FALSE
                        AND (lot.locationId IS NULL OR lot.locationId = 0))
                    OR (site.isLocation = TRUE
                        AND lot.locationId IS NOT NULL AND lot.locationId <> 0)
              )
            """)
    List<LotMaster> findTransferLotsBulk(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.itemId IN :itemIds
              AND lot.siteId IN :siteIds
              AND lot.warehouseId IN :warehouseIds
              AND lot.status = :status
              AND lot.available > 0
            """)
    List<LotMaster> findTransferLotsBulk(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );

    /**
     * Tìm tất cả lot khả dụng cho phân bổ theo FEFO (expiredDate ASC)
     */
    @Deprecated
    @Query("SELECT lot FROM LotMaster lot " +
            " WHERE lot.companyId = :companyId " +
            " AND lot.itemId = :itemId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND lot.siteId = :siteId " +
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
            " AND lot.itemId = :itemId " +
            " AND lot.warehouseId = :warehouseId " +
            " AND lot.siteId = :siteId " +
            " AND lot.status = :status and lot.unit = :unit " +
            " AND lot.available > 0 " +
            " ORDER BY lot.expiredDate ASC")
    List<LotMaster> findAvailableLotsForAllocationFefoByIds(@Param("companyId") Long companyId,
                                                             @Param("itemId") Long itemId,
                                                             @Param("unit") String unit,
                                                             @Param("warehouseId") Long warehouseId,
                                                             @Param("siteId") Long siteId,
                                                             @Param("status") Integer status);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT lot
            FROM LotMaster lot
            JOIN Item item ON item.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            WHERE lot.companyId = :cid
                AND ('#' IN (:lotCodes) OR lot.code IN :lotCodes)
                AND (item.code IN :itemCodes)
                AND (warehouse.code IN :warehouseCodes)
                AND (site.code IN :siteCodes)
                AND (lot.status = 1)
                AND (lot.available > 0)
            ORDER BY lot.createDate ASC
            """)
    Stream<LotMaster> findDataBy(
            @Param("cid") Long cid,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes
    );
     */
    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :cid
                AND ('#' IN (:lotCodes) OR lot.code IN :lotCodes)
                AND (lot.itemId IN :itemIds)
                AND (lot.warehouseId IN :warehouseIds)
                AND (lot.siteId IN :siteIds)
                AND (lot.status = 1)
                AND (lot.available > 0)
            ORDER BY lot.createDate ASC
            """)
    Stream<LotMaster> findDataBy(
            @Param("cid") Long cid,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, item.code,
                    lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            JOIN Item item ON item.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            WHERE lot.companyId = :companyId
                AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
                AND (item.code IN :itemCodes)
                AND (warehouse.code IN :warehouseCodes)
                AND (site.code IN :siteCodes)
                AND (lot.status = :status)
                AND (lot.available > 0)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("companyId") Long companyId,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                lot.invTransactionId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
                AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
                AND (lot.itemId IN :itemIds)
                AND (lot.warehouseId IN :warehouseIds)
                AND (lot.siteId IN :siteIds)
                AND (lot.status = :status)
                AND (lot.available > 0)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("companyId") Long companyId,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, item.code,
                    lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            JOIN Item item ON item.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            WHERE lot.companyId = :companyId
                AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
                AND (-1 = :status OR lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("companyId") Long companyId,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                lot.invTransactionId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
                AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
                AND (-1 = :status OR lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("companyId") Long companyId,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("status") Integer status
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, i.code,
                    lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            LEFT JOIN Item i ON i.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (-1 IN :invTransactionIds OR lot.invTransactionId IN :invTransactionIds)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                lot.invTransactionId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (-1 IN :invTransactionIds OR lot.invTransactionId IN :invTransactionIds)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, item.code,
                    lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            JOIN Item item ON item.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            WHERE lot.companyId = :cid
                AND (item.code IN :itemCodes)
                AND (warehouse.code IN :warehouseCodes)
                AND (site.code IN :siteCodes)
                AND (-1 = :status OR lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterDTOsBy(
            @Param("cid") Long cid,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                lot.invTransactionId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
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

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, ivt.refId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, i.code, lot.receiverDate, lot.expiredDate,
                    lot.quantity, lot.available, lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            JOIN InvTransaction ivt ON ivt.id = lot.invTransactionId
            LEFT JOIN Item i ON i.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            WHERE lot.companyId = :cid
                AND (-1 IN :refIds OR ivt.refId IN :refIds OR ivt.id IN :refIds)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterByRefIds(
            @Param("cid") Long cid,
            @Param("refIds") Set<Long> refIds
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                lot.invTransactionId,
                ivt.refId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            JOIN InvTransaction ivt ON ivt.id = lot.invTransactionId
            WHERE lot.companyId = :cid
                AND (-1 IN :refIds OR ivt.refId IN :refIds OR ivt.id IN :refIds)
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> getLotMasterByRefIds(
            @Param("cid") Long cid,
            @Param("refIds") Set<Long> refIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, lot.invTransactionId, ivt.refId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, item.code, lot.receiverDate, lot.expiredDate,
                    lot.quantity, lot.available, lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
                FROM LotMaster lot
                JOIN InvTransaction ivt ON ivt.lotId = lot.id
                JOIN Item item ON item.id = lot.itemId
                JOIN Site site ON site.id = lot.siteId
                JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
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
     */
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id,
                    lot.code,
                    lot.transCode,
                    lot.type,
                    lot.invHeaderId,
                    lot.invTransactionId,
                    ivt.refId,
                    lot.index,
                    lot.itemId,
                    lot.siteId,
                    lot.warehouseId,
                    lot.locationId,
                    lot.locationType,
                    lot.receiverDate,
                    lot.expiredDate,
                    lot.quantity,
                    lot.available,
                    lot.unit,
                    lot.unitCost,
                    lot.totalAmount,
                    lot.description,
                    lot.companyId,
                    lot.createDate,
                    lot.createBy,
                    lot.modifiedDate,
                    lot.updateBy,
                    lot.version,
                    lot.status,
                    lot.manufacturedAt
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

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, ivh.code, lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, i.code, i.name,
                    i.accountId, lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            LEFT JOIN Item i ON i.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (lot.id = :id)
            """)
    Optional<LotMasterDTO> findById(@Param("cid") Long cid, @Param("id") Long id);
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                lot.id,
                lot.code,
                lot.transCode,
                lot.type,
                lot.invHeaderId,
                ivh.code,
                lot.invTransactionId,
                lot.index,
                lot.itemId,
                lot.siteId,
                lot.warehouseId,
                lot.locationId,
                lot.locationType,
                lot.receiverDate,
                lot.expiredDate,
                lot.quantity,
                lot.available,
                lot.unit,
                lot.unitCost,
                lot.totalAmount,
                lot.description,
                lot.companyId,
                lot.createDate,
                lot.createBy,
                lot.modifiedDate,
                lot.updateBy,
                lot.version,
                lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (lot.id = :id)
            """)
    Optional<LotMasterDTO> findById(@Param("cid") Long cid, @Param("id") Long id);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeaderId, ivh.code, lot.invTransactionId, lot.index,
                    lot.itemId, lot.siteId, lot.warehouseId, lot.locationId,
                    site.code, warehouse.code, location.code, lot.locationType, i.code, i.name,
                    i.accountId, lot.receiverDate, lot.expiredDate, lot.quantity, lot.available,
                    lot.unit, lot.unitCost, lot.totalAmount, lot.description,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status,
                lot.manufacturedAt
            )
            FROM LotMaster lot
            LEFT JOIN Item i ON i.id = lot.itemId
            JOIN Site site ON site.id = lot.siteId
            JOIN Warehouse warehouse ON warehouse.id = lot.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = lot.locationId
            LEFT JOIN InvHeader ivh ON ivh.id = lot.invHeaderId
            WHERE lot.companyId = :cid
                AND (
                    LOWER(
                        CONCAT(
                            COALESCE(lot.code, ''),
                            COALESCE(i.code, '')
                        )
                    )
                    LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                )
                AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
                AND ('#' IN :siteCodes OR site.code IN :siteCodes)
                AND ('#' IN :warehouseCodes OR warehouse.code IN :warehouseCodes)
                AND ('#' IN :locationCodes OR location.code IN :locationCodes)
                AND ('#' IN :itemCodes OR i.code IN :itemCodes)
                AND (lot.status = :status)
            ORDER BY lot.expiredDate ASC
            """)
    Page<LotMasterDTO> searchExtra(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("status") Integer status,
            Pageable pageable
    );
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query(value = """
            WITH matched_header AS (
                SELECT id, code, company_id
                FROM scm_inv_service.inv_header
                WHERE company_id = :cid
                  AND code IN (:refHeaderCodes)
            ),
            filtered_transaction AS (
                SELECT
                    it.id,
                    it.ref_id,
                    it.inv_header_id,
                    it.site_id,
                    it.warehouse_id,
                    it.location_id,
                    it.item_id,
                    COALESCE(it.ref_header_code, mh.code) AS ref_header_code,
                    it.lot_id
                FROM scm_inv_service.inv_transaction it
                LEFT JOIN matched_header mh ON mh.id = it.inv_header_id
                WHERE it.company_id = :cid
                  AND (it.ref_header_code IN (:refHeaderCodes) OR mh.id IS NOT NULL)
            ),

            gr_header AS (
                SELECT id, code, company_id
                FROM scm_inv_service.inv_header
                WHERE company_id = :cid
            ),

            lot_ids AS (
                SELECT DISTINCT lot_id
                FROM filtered_transaction
                WHERE lot_id IS NOT NULL
            ),

            lot_summary AS (
                SELECT
                    lh.lot_id,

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
                    SUM(CASE WHEN lh.action = 'TRANSFER' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS transfer_in,
                    SUM(CASE WHEN lh.action = 'TRANSFER' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS transfer_out

                FROM scm_inv_service.lot_history lh
                JOIN lot_ids li
                    ON li.lot_id = lh.lot_id
                GROUP BY lh.lot_id
            )

            SELECT
                COALESCE(it.ref_id, it.id) AS transactionId,
                it.site_id          AS siteId,
                site.code           AS siteCode,
                it.warehouse_id     AS warehouseId,
                warehouse.code      AS warehouseCode,
                it.location_id      AS locationId,
                it.item_id          AS itemId,
                item.code           AS itemCode,

                gh.id               AS headerId,
                gh.code             AS headerCode,
                gh.company_id       AS companyId,

                it.lot_id           AS lotId,
                lm.code             AS lotCode,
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
            JOIN scm_inv_service.site site ON site.id = it.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
            JOIN scm_inv_service.item item ON item.id = it.item_id
            LEFT JOIN lot_summary ls ON ls.lot_id = it.lot_id;
            """, nativeQuery = true)
    Stream<LotInventoryResponse> getLotInventory(
            @Param("cid") Long cid,
            @Param("refHeaderCodes") Set<String> refHeaderCodes
    );
     */
    @Query(value = """
            WITH matched_header AS (
                SELECT id, code, company_id
                FROM scm_inv_service.inv_header
                WHERE company_id = :cid
                  AND code IN (:refHeaderCodes)
            ),
            filtered_transaction AS (
                SELECT
                    it.id,
                    it.ref_id,
                    it.inv_header_id,
                    it.site_id,
                    it.warehouse_id,
                    it.location_id,
                    it.item_id,
                    COALESCE(it.ref_header_code, mh.code) AS ref_header_code,
                    it.lot_id
                FROM scm_inv_service.inv_transaction it
                LEFT JOIN matched_header mh ON mh.id = it.inv_header_id
                WHERE it.company_id = :cid
                  AND (it.ref_header_code IN (:refHeaderCodes) OR mh.id IS NOT NULL)
            ),
            gr_header AS (
                SELECT id, code, company_id
                FROM scm_inv_service.inv_header
                WHERE company_id = :cid
            ),
            lot_ids AS (
                SELECT DISTINCT lot_id
                FROM filtered_transaction
                WHERE lot_id IS NOT NULL
            ),
            lot_summary AS (
                SELECT
                    lh.lot_id,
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
                    SUM(CASE WHEN lh.action = 'TRANSFER' AND lh.command = 'INCREASE' THEN lh.quantity ELSE 0 END) AS transfer_in,
                    SUM(CASE WHEN lh.action = 'TRANSFER' AND lh.command = 'DECREASE' THEN lh.quantity ELSE 0 END) AS transfer_out
                FROM scm_inv_service.lot_history lh
                JOIN lot_ids li
                    ON li.lot_id = lh.lot_id
                GROUP BY lh.lot_id
            )
            SELECT
                COALESCE(it.ref_id, it.id) AS transactionId,
                it.site_id          AS siteId,
                it.warehouse_id     AS warehouseId,
                it.location_id      AS locationId,
                it.item_id          AS itemId,
                gh.id               AS headerId,
                gh.code             AS headerCode,
                gh.company_id       AS companyId,
                it.lot_id           AS lotId,
                lm.code             AS lotCode,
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
            LEFT JOIN lot_summary ls ON ls.lot_id = it.lot_id;
            """, nativeQuery = true)
    Stream<LotInventoryResponse> getLotInventory(
            @Param("cid") Long cid,
            @Param("refHeaderCodes") Set<String> refHeaderCodes
    );

    List<LotMaster> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    Stream<LotMaster> streamAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<LotMaster> findByCompanyId(Long companyId);

    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                /* s.code AS siteCode, s.name AS siteName, w.code AS warehouseCode,
                w.name AS warehouseName, i.code AS itemCode, i.name AS itemName, */
                lm.site_id AS siteId,
                lm.warehouse_id AS warehouseId,
                lm.item_id AS itemId,
                CASE
                    WHEN (CURRENT_DATE - lm.receiver_date::date) <= 30 THEN 'Tồn 1 – 30'
                    WHEN (CURRENT_DATE - lm.receiver_date::date) <= 60 THEN 'Tồn 31 – 60'
                    WHEN (CURRENT_DATE - lm.receiver_date::date) <= 90 THEN 'Tồn 61 – 90'
                    ELSE 'Tồn > 90'
                END AS inventoryAgeGroup,
                SUM(lm.available) AS totalAvailable
            FROM scm_inv_service.lot_master lm
            /* INNER JOIN scm_inv_service.site s ON s.id = lm.site_id AND s.company_id = :companyId
            INNER JOIN scm_inv_service.warehouse w ON w.id = lm.warehouse_id AND w.company_id = :companyId
            INNER JOIN scm_inv_service.item i ON i.id = lm.item_id AND i.company_id = :companyId */
            WHERE lm.company_id = :companyId
            GROUP BY
                /* lm.site_id, s.name, lm.warehouse_id, w.name, i.code, i.name, inventoryAgeGroup, s.code, w.code */
                lm.site_id, lm.warehouse_id, lm.item_id, inventoryAgeGroup
            """, nativeQuery = true)
    List<Object[]> findInventoryByAgeGroup(@Param("companyId") Long companyId);

    @Query("""
            SELECT lot FROM LotMaster lot
            WHERE lot.companyId=:cid AND lot.id IN :ids
              AND (-1L IN :warehouseIds OR lot.warehouseId IN :warehouseIds)
            """)
    Stream<LotMaster> streamByIdsAndWarehouses(@Param("cid") Long cid,
            @Param("warehouseIds") Set<Long> warehouseIds, @Param("ids") Set<Long> ids);

    @Query("""
            SELECT lot.id AS id, lot.unit AS unit, lot.unitCost AS unitCost,
                   lot.code AS code, lot.available AS available
            FROM LotMaster lot WHERE lot.companyId=:cid AND lot.itemId IN :itemIds
              AND (-1L IN :warehouseIds OR lot.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR lot.locationId IN :locationIds)
              AND (:unit='#' OR lot.unit=:unit) AND lot.status=:status
            ORDER BY lot.createDate DESC
            """)
    Stream<LotBasicResponse> streamBasicByCatalogIds(@Param("cid") Long cid,
            @Param("itemIds") Set<Long> itemIds, @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds, @Param("unit") String unit, @Param("status") Integer status);

    @Query("""
            SELECT NEW com.xdp.inv.dto.response.LotMasterResponse(
                lot.id,
                lot.code,
                lot.itemId,
                lot.receiverDate,
                lot.siteId,
                lot.warehouseId,
                lot.expiredDate,
                lot.locationId,
                lot.locationType,
                lot.quantity,
                lot.available,
                lot.totalAmount,
                lot.status,
                lot.unit,
                lot.unitCost
            )
            FROM LotMaster lot JOIN InvTransaction tran ON tran.id=lot.invTransactionId AND tran.companyId=lot.companyId
            WHERE lot.companyId=:cid AND tran.invHeaderId=:headerId
              AND (:code='#' OR lot.code LIKE CONCAT('%',:code,'%'))
              AND (-1L IN :itemIds OR lot.itemId IN :itemIds)
              AND (CAST(:fromExpired AS timestamp) IS NULL OR lot.expiredDate>=:fromExpired)
              AND (CAST(:toExpired AS timestamp) IS NULL OR lot.expiredDate<=:toExpired)
              AND (:status=-1 OR lot.status=:status)
            ORDER BY lot.createDate DESC
            """)
    Page<LotMasterResponse> findPageByHeaderAndItemIds(@Param("cid") Long cid, @Param("headerId") Long headerId,
            @Param("code") String code, @Param("itemIds") Set<Long> itemIds,
            @Param("fromExpired") Instant fromExpired, @Param("toExpired") Instant toExpired,
            @Param("status") Integer status, Pageable pageable);

    @Query("""
            SELECT lot FROM LotMaster lot WHERE lot.companyId=:cid
              AND (-1L IN :itemIds OR lot.itemId IN :itemIds)
              AND (-1L IN :siteIds OR lot.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR lot.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR lot.locationId IN :locationIds)
              AND ('#' IN :lotCodes OR lot.code IN :lotCodes)
              AND (:lotCode='#' OR LOWER(lot.code) LIKE CONCAT('%',LOWER(:lotCode),'%'))
              AND (CAST(:fromExpired AS timestamp) IS NULL OR lot.expiredDate>=:fromExpired)
              AND (CAST(:toExpired AS timestamp) IS NULL OR lot.expiredDate<=:toExpired)
              AND (:fromUnitCost IS NULL OR :fromUnitCost=-1 OR lot.unitCost>=:fromUnitCost)
              AND (:toUnitCost IS NULL OR :toUnitCost=-1 OR lot.unitCost<=:toUnitCost)
              AND (:status=-1 OR lot.status=:status)
              AND (-1L IN :readAllSites OR lot.siteId IN :readAllSites
                   OR (lot.siteId IN :readOwnSites AND (lot.createBy=:uid OR lot.createBy='system')))
            ORDER BY lot.createDate DESC, lot.id DESC
            """)
    Stream<LotMaster> streamSearchCandidates(@Param("cid") Long cid, @Param("uid") String uid,
            @Param("itemIds") Set<Long> itemIds, @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds, @Param("locationIds") Set<Long> locationIds,
            @Param("lotCodes") Set<String> lotCodes, @Param("lotCode") String lotCode,
            @Param("fromExpired") Instant fromExpired, @Param("toExpired") Instant toExpired,
            @Param("fromUnitCost") BigDecimal fromUnitCost, @Param("toUnitCost") BigDecimal toUnitCost,
            @Param("status") Integer status, @Param("readAllSites") Set<Long> readAllSites,
            @Param("readOwnSites") Set<Long> readOwnSites);

    @Query("""
            SELECT NEW com.xdp.inv.dto.request.LotMasterRequest(
                trans.id,
                trans.code,
                trans.invHeaderId,
                header.transCode,
                header.type,
                trans.itemId,
                trans.siteId,
                trans.warehouseId,
                trans.locationId,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.unitBase,
                trans.unitCost,
                trans.totalAmount,
                trans.description,
                trans.state,
                header.transDate,
                trans.manufacturedAt,
                trans.expiredAt,
                header.invoiceNo,
                header.code
            )
            FROM InvTransaction trans JOIN InvHeader header ON header.id=trans.invHeaderId AND header.companyId=trans.companyId
            WHERE trans.companyId=:companyId AND trans.invHeaderId=:invHeaderId AND trans.status=1
            ORDER BY trans.createDate DESC
            """)
    List<LotMasterRequest> findItemTransactionsForLot(@Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId);
}
