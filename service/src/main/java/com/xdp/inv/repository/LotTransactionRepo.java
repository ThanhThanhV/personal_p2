package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface LotTransactionRepo extends BaseRepo<LotTransaction, Long> {

    List<LotTransaction> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<LotTransaction> findAllByCompanyIdAndRefCodeIn(Long companyId, Set<String> refCodes);

    Stream<LotTransaction> findByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    List<LotTransaction> findByCompanyIdAndInvHeaderIdIn(Long companyId, Set<Long> invHeaderId);

    List<LotTransaction> findAllByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    Stream<LotTransaction> streamAllByCompanyIdAndInvHeaderIdIn(
            Long companyId,
            Set<Long> invHeaderIds
    );

    Stream<LotTransaction> findByCompanyIdAndInvTransactionIdIn(Long cid, Set<Long> invTransactionIds);

    List<LotTransaction> findAllByCompanyIdAndInvTransactionIdIn(Long cid, Set<Long> invTransactionIds);

    /**
     * Lấy snapshot giá chuẩn đã gắn với lớp giá/lô. Sắp xếp cũ nhất trước để một lô
     * luôn kế thừa giá chuẩn của giao dịch tạo lô, không lấy giá Item hiện tại.
     */
    @Query("""
            SELECT lt
            FROM LotTransaction lt
            JOIN InvHeader header
              ON header.id = lt.invHeaderId AND header.companyId = lt.companyId
            WHERE lt.companyId = :cid
              AND lt.lotId IN :lotIds
              AND lt.standardCost IS NOT NULL
              AND lt.standardCost > 0
              AND header.status = 1
            ORDER BY lt.createDate ASC, lt.id ASC
            """)
    Stream<LotTransaction> findStandardCostSnapshotsByLotIds(
            @Param("cid") Long cid,
            @Param("lotIds") Set<Long> lotIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id, lt.invHeaderId, lt.invTransactionId,
                    lt.lotId, lt.itemId, lt.siteId, lt.warehouseId, lt.locationId, lm.code,
                    it.code, it.name, COALESCE(invt.pricingMethod, it.pricingMethod), it.unit,
                    site.code, warehouse.code, location.code, lt.locationType, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, COALESCE(lt.standardCost, invt.standardCost, it.standardCost), lt.unitCost, lt.unitCostAtTime, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                    LEFT JOIN Site site ON site.id = lt.siteId
                    LEFT JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                WHERE lt.companyId = :cid
                  AND (
                      (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR COALESCE(:keyword, '#') = '#')
                  )
                  AND (lt.invHeaderId = :invHeaderId)
                  AND (it.code = :itemCode OR :itemCode = '#')
                  AND (lm.code = :lotCode OR :lotCode = '#')
                  AND (lt.status = :status OR :status = -1)
                ORDER BY lt.createDate ASC
            """)
    Page<LotTransactionDTO> search(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("invHeaderId") Long invHeaderId,
            @Param("itemCode") String itemCode,
            @Param("lotCode") String lotCode,
            @Param("status") Integer status,
            Pageable pageable
    );
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT lt
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId = :invHeaderId)
                    AND (-1 IN :ignoreIds OR lt.id NOT IN (:ignoreIds))
                ORDER BY lt.createDate DESC
            """)
    Stream<LotTransaction> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("ignoreIds") Set<Long> ignoreIds
    );
     */
    @Query("""
                SELECT lt
                FROM LotTransaction lt
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId = :invHeaderId)
                    AND (-1 IN :ignoreIds OR lt.id NOT IN (:ignoreIds))
                ORDER BY lt.createDate DESC
                """)
    Stream<LotTransaction> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                     lt.id, lt.invHeaderId, lt.invTransactionId,
                     lt.lotId, lt.itemId, lt.siteId, lt.warehouseId, lt.locationId, lm.code,
                     it.code, it.name, COALESCE(invt.pricingMethod, it.pricingMethod), it.unit,
                     site.code, warehouse.code,
                     COALESCE(location.code, lotLocation.code),
                     COALESCE(lt.locationType, lm.locationType),
                     lt.refCode, lt.refType, lt.unit,
                     lt.quantity, COALESCE(lt.standardCost, invt.standardCost, it.standardCost), lt.unitCost, lt.unitCostAtTime,
                     lt.transCode, lt.expiredDate, lt.reason, lt.action,
                     invt.adjustDiffAmount, invt.totalAmount,
                     lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                     lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                    LEFT JOIN Site site ON site.id = lt.siteId
                    LEFT JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                    LEFT JOIN WarehouseLocation lotLocation ON lotLocation.id = lm.locationId
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId = :invHeaderId)
                ORDER BY lt.createDate DESC
            """)
    Stream<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );
     */
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id,
                    lt.invHeaderId,
                    lt.invTransactionId,
                    lt.lotId,
                    lt.itemId,
                    lt.siteId,
                    lt.warehouseId,
                    lt.locationId,
                    lm.code,
                    invt.pricingMethod,
                    invt.unitBase,
                    COALESCE(lt.locationType, lm.locationType),
                    lt.refCode,
                    lt.refType,
                    lt.unit,
                    lt.quantity,
                    COALESCE(lt.standardCost, invt.standardCost),
                    lt.unitCost,
                    lt.unitCostAtTime,
                    lt.transCode,
                    lt.expiredDate,
                    lt.reason,
                    lt.action,
                    invt.adjustDiffAmount,
                    invt.totalAmount,
                    lt.companyId,
                    lt.createDate,
                    lt.createBy,
                    lt.modifiedDate,
                    lt.updateBy,
                    lt.version,
                    lt.status,
                    lm.locationId
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId = :invHeaderId)
                ORDER BY lt.createDate DESC
                """)
    Stream<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id, lt.invHeaderId, lt.invTransactionId,
                    lt.lotId, lt.itemId, lt.siteId, lt.warehouseId, lt.locationId, lm.code,
                    it.code, it.name, COALESCE(invt.pricingMethod, it.pricingMethod), it.unit,
                    site.code, warehouse.code, location.code, lt.locationType, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, COALESCE(lt.standardCost, invt.standardCost, it.standardCost), lt.unitCost, lt.unitCostAtTime, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                    LEFT JOIN Site site ON site.id = lt.siteId
                    LEFT JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                WHERE lt.companyId = :cid
                    AND (lt.invTransactionId IN :invTransactionIds)
                ORDER BY lt.createDate DESC
            """)
    Stream<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );
     */
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id,
                    lt.invHeaderId,
                    lt.invTransactionId,
                    lt.lotId,
                    lt.itemId,
                    lt.siteId,
                    lt.warehouseId,
                    lt.locationId,
                    lm.code,
                    invt.pricingMethod,
                    invt.unitBase,
                    lt.locationType,
                    lt.refCode,
                    lt.refType,
                    lt.unit,
                    lt.quantity,
                    COALESCE(lt.standardCost, invt.standardCost),
                    lt.unitCost,
                    lt.unitCostAtTime,
                    lt.transCode,
                    lt.expiredDate,
                    lt.reason,
                    lt.action,
                    lt.companyId,
                    lt.createDate,
                    lt.createBy,
                    lt.modifiedDate,
                    lt.updateBy,
                    lt.version,
                    lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                WHERE lt.companyId = :cid
                    AND (lt.invTransactionId IN :invTransactionIds)
                ORDER BY lt.createDate DESC
                """)
    Stream<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.lotId, lt.itemId, lt.siteId, lt.warehouseId, lt.locationId,
                    lot.code, lt.unit, item.code, site.code, warehouse.code, lt.quantity
                )
                FROM LotTransaction lt
                JOIN LotMaster lot ON lot.id = lt.lotId
                JOIN Item item ON item.id = lt.itemId
                JOIN Site site ON site.id = lt.siteId
                JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                WHERE lt.companyId = :cid
                  AND (lt.invTransactionId IN :invTransactionIds)
                  AND lt.status = 5
            """)
    List<LotTransactionDTO> findLotTransactions(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.lotId, lt.itemId, lt.siteId, lt.warehouseId, lt.locationId,
                    lot.code, lt.invTransactionId, lt.unit, item.code, site.code, warehouse.code, lt.quantity
                )
                FROM LotTransaction lt
                JOIN InvTransaction t
                    ON t.id = lt.invTransactionId
                JOIN InvHeader h
                    ON h.id = t.invHeaderId
                JOIN LotMaster lot ON lot.id = lt.lotId
                JOIN Item item ON item.id = lt.itemId
                JOIN Site site ON site.id = lt.siteId
                JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                WHERE lt.companyId = :cid
                  AND lot.code IN :lotCodes
                  AND h.status = 1
            """)
    Stream<LotTransactionDTO> findTransactionByLotCodes(
            @Param("cid") Long cid,
            @Param("lotCodes") Set<String> lotCodes
    );
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id, lt.invHeaderId, lt.invTransactionId,
                    lt.lotId, lt.itemId, lt.siteId, lt.warehouseId, lt.locationId, lm.code,
                    it.code, it.name, COALESCE(invt.pricingMethod, it.pricingMethod), it.unit,
                    site.code, warehouse.code, location.code, lt.locationType, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, COALESCE(lt.standardCost, invt.standardCost, it.standardCost), lt.unitCost, lt.unitCostAtTime, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                    LEFT JOIN Site site ON site.id = lt.siteId
                    LEFT JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId IN :headerIds)
                ORDER BY lt.createDate DESC
            """)
    Stream<LotTransactionDTO> findByHeaderIds(
            @Param("cid") Long cid,
            @Param("headerIds") Set<Long> headerIds
    );
     */
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id,
                    lt.invHeaderId,
                    lt.invTransactionId,
                    lt.lotId,
                    lt.itemId,
                    lt.siteId,
                    lt.warehouseId,
                    lt.locationId,
                    lm.code,
                    invt.pricingMethod,
                    invt.unitBase,
                    lt.locationType,
                    lt.refCode,
                    lt.refType,
                    lt.unit,
                    lt.quantity,
                    COALESCE(lt.standardCost, invt.standardCost),
                    lt.unitCost,
                    lt.unitCostAtTime,
                    lt.transCode,
                    lt.expiredDate,
                    lt.reason,
                    lt.action,
                    lt.companyId,
                    lt.createDate,
                    lt.createBy,
                    lt.modifiedDate,
                    lt.updateBy,
                    lt.version,
                    lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId AND invt.companyId = lt.companyId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId IN :headerIds)
                ORDER BY lt.createDate DESC
                """)
    Stream<LotTransactionDTO> findByHeaderIds(
            @Param("cid") Long cid,
            @Param("headerIds") Set<Long> headerIds
    );

    /**
     * Tìm tất cả LotAction theo invHeaderId và trạng thái PICK
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.invHeaderId = :invHeaderId AND la.status = :status")
    List<LotTransaction> findByInvHeaderAndPickStatus(@Param("companyId") Long companyId,
                                                      @Param("invHeaderId") Long invHeaderId,
                                                      @Param("status") Integer status);

    /**
     * Tìm tất cả LotAction đã hết hạn (pickExpiredDate < now)
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.status = 0  AND la.expiredDate < :now")
    List<LotTransaction> findExpiredReservedActions(@Param("companyId") Long companyId, @Param("now") Instant now);

    /**
     * Tìm tất cả LotAction theo invHeaderId và invTransactionId với trạng thái RESERVED
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.invHeaderId = :invHeaderId AND la.invTransactionId = :invTransactionId AND la.status = 5")
    List<LotTransaction> findByInvHeaderAndInvTransactionId(@Param("companyId") Long companyId,
                                                            @Param("invHeaderId") Long invHeaderId,
                                                            @Param("invTransactionId") Long invTransactionId);

    /**
     * Tìm tất cả LotAction theo invHeaderId và invTransactionId với trạng thái RESERVED
     */
    @Query("""
            SELECT COALESCE(SUM(la.quantity), 0)
            FROM LotTransaction la
            WHERE la.companyId = :cid
            AND la.invTransactionId = :invTransactionId
            AND la.status = 5
            """)
    BigDecimal getPickByTransaction(@Param("cid") Long cid,
                                    @Param("invTransactionId") Long invTransactionId);

    @Query("""
                SELECT lot.code, SUM(la.quantity)
                FROM LotTransaction la
                JOIN LotMaster lot ON lot.id = la.lotId
                WHERE la.companyId = :companyId
                  AND la.invTransactionId IN :invTransactionIds
                  AND la.status = 5
                GROUP BY lot.code
                """)
    List<Object[]> getPickByTransactionsRaw(@Param("companyId") Long companyId,
                                            @Param("invTransactionIds") Set<Long> invTransactionIds);

    /**
     * Tìm tất cả LotAction theo itemId và warehouseId với trạng thái RESERVED
     */
    /*@Query("SELECT la.lotId as lotId, lot.code as lotCode,lot.quantity as quantity, " +
            "      la.unit as unit, la.unitCost as unitCost, la.quantity as pick,la.expiredDate as expiredDate" +
            " FROM LotTransaction la inner join LotMaster lot on la.lotId=lot.id " +
            " WHERE la.companyId = :companyId and la.invTransactionId= :invTransactionId AND la.itemId = :itemId " +
            "AND la.warehouseId = :warehouseId AND la.status = 5")
    List<PickItem> findReservedByItemAndWarehouse(@Param("companyId") Long companyId,
                                                  @Param("invTransactionId") Long invTransactionId,
                                                  @Param("itemId") Long itemId,
                                                  @Param("warehouseId") Long warehouseId);*/
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT
                    lot.code            AS lotCode,
                    lot.available       AS quantity,
                    la.unit             AS unit,
                    COALESCE(invt.pricingMethod, item.pricingMethod) AS pricingMethod,
                    CASE
                        WHEN COALESCE(invt.pricingMethod, item.pricingMethod) = 'MOVING_AVERAGE'
                            THEN COALESCE(is.averageCost, la.unitCostAtTime)
                        ELSE la.unitCostAtTime
                    END                 AS unitCost,
                    la.quantity         AS pick,
                    la.expiredDate      AS expiredDate
                FROM LotTransaction la
                    INNER JOIN InvHeader ih ON ih.id = la.invHeaderId
                    LEFT JOIN InvTransaction invt ON invt.id = la.invTransactionId AND invt.companyId = la.companyId
                    INNER JOIN LotMaster lot ON la.lotId = lot.id
                    INNER JOIN Item item ON la.itemId = item.id
                    LEFT JOIN ItemSite is
                        ON is.itemId = la.itemId
                        AND is.companyId = la.companyId
                        AND (:isCompany = TRUE OR is.siteId = la.siteId)
                WHERE la.companyId = :companyId
                  AND la.invTransactionId = :invTransactionId
                  AND la.itemId = :itemId
                  AND la.warehouseId = :warehouseId
                  AND la.status = 5
            """)
    List<PickItem> findReservedByItemAndWarehouseV2(
            @Param("companyId") Long companyId,
            @Param("invTransactionId") Long invTransactionId,
            @Param("itemId") Long itemId,
            @Param("warehouseId") Long warehouseId,
            @Param("isCompany") Boolean isCompany
    );
     */
    @Query("""
                SELECT
                    lot.code            AS lotCode,
                    lot.available       AS quantity,
                    la.unit             AS unit,
                    COALESCE(invt.pricingMethod, :itemPricingMethod) AS pricingMethod,
                    CASE
                        WHEN COALESCE(invt.pricingMethod, :itemPricingMethod) = 'MOVING_AVERAGE'
                            THEN COALESCE(is.averageCost, la.unitCostAtTime)
                        ELSE la.unitCostAtTime
                    END                 AS unitCost,
                    la.quantity         AS pick,
                    la.expiredDate      AS expiredDate
                FROM LotTransaction la
                    INNER JOIN InvHeader ih ON ih.id = la.invHeaderId
                    LEFT JOIN InvTransaction invt ON invt.id = la.invTransactionId AND invt.companyId = la.companyId
                    INNER JOIN LotMaster lot ON la.lotId = lot.id
                    LEFT JOIN ItemSite is
                        ON is.itemId = la.itemId
                        AND is.companyId = la.companyId
                        AND (:isCompany = TRUE OR is.siteId = la.siteId)
                WHERE la.companyId = :companyId
                  AND la.invTransactionId = :invTransactionId
                  AND la.itemId = :itemId
                  AND la.warehouseId = :warehouseId
                  AND la.status = 5
                """)
    List<PickItem> findReservedByItemAndWarehouseV2(
            @Param("companyId") Long companyId,
            @Param("invTransactionId") Long invTransactionId,
            @Param("itemId") Long itemId,
            @Param("warehouseId") Long warehouseId,
            @Param("isCompany") Boolean isCompany,
            @Param("itemPricingMethod") String itemPricingMethod
    );

    /**
     * Tính tổng số lượng đã reserve cho lot
     */
    /*@Query("SELECT COALESCE(SUM(la.quantity), 0) FROM LotTransaction la WHERE la.companyId = :companyId AND la.lotId = :lotId AND la.status = 5")
    Double getTotalReservedQuantity(@Param("companyId") Long companyId, @Param("lotId") Long lotId);*/

    /*@Query("SELECT la.lotId as id,COALESCE(SUM(la.quantity), 0) as quantity FROM LotTransaction la WHERE la.companyId = :companyId AND " +
            "la.lotId in :lotIds AND la.status = 5 group by la.lotId")
    List<Map<String, Object>> getTotalReservedQuantity(@Param("companyId") Long companyId, @Param("lotIds") Set<Long> lotIds);*/


    /**
     * Tính tổng số lượng đã reserve cho item và warehouse
     */
    /*@Query("SELECT COALESCE(SUM(la.quantity), 0) FROM LotTransaction la WHERE la.companyId = :companyId AND la.itemId = :itemId AND la.warehouseId = :warehouseId AND la.status = 5")
    Double getTotalReservedQuantityByItemAndWarehouse(@Param("companyId") Long companyId,
                                                      @Param("itemId") Long itemId,
                                                      @Param("warehouseId") Long warehouseId);*/

    // void deleteByCompanyIdAndInvTransactionIdIn(Long cid, Set<Long> invTransactionIds);

    void deleteByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    void deleteByCompanyIdAndRefCodeIn(Long cid, Set<String> refCodes);

    List<LotTransaction> findAllByRefCodeIn(Set<String> refCodes);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT lt
                FROM LotTransaction lt
                JOIN InvHeader h ON h.id = lt.invHeaderId
                JOIN Item i ON i.id = lt.itemId
                WHERE h.status = 1
                  AND i.pricingMethod = :pricingMethod
                  AND h.transDate BETWEEN :fromDate AND :toDate
                  AND h.companyId = :cid
                  AND lt.refCode IS NOT NULL
            """)
    List<LotTransaction> findAllByPeriod(@Param("cid") Long cid,
                                         @Param("fromDate") Instant fromDate,
                                         @Param("toDate") Instant toDate,
                                         @Param("pricingMethod") String pricingMethod);
     */
    @Query("""
                SELECT lt
                FROM LotTransaction lt
                JOIN InvHeader h ON h.id = lt.invHeaderId
                WHERE h.status = 1
                  AND (h.canceled IS NULL OR h.canceled = false)
                  AND (h.refType IS NULL OR h.refType NOT IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST'))
                  AND lt.status <> 0
                  AND lt.companyId = :cid
                  AND h.transDate >= :fromDate
                  AND h.transDate < :toDate
                  AND h.companyId = :cid
                  AND lt.refCode IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1
                      FROM InvHeader cancelOrRepost
                      WHERE cancelOrRepost.companyId = h.companyId
                        AND cancelOrRepost.refType IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST')
                        AND cancelOrRepost.refCode = h.code
                  )
                """)
    List<LotTransaction> findAllByPeriod(@Param("cid") Long cid,
                                         @Param("fromDate") Instant fromDate,
                                         @Param("toDate") Instant toDate);

    @Query("""
            SELECT COALESCE(SUM(lt.quantity), 0)
            FROM LotTransaction lt
            JOIN InvHeader h ON h.id = lt.invHeaderId
            WHERE lt.companyId = :companyId
              AND lt.lotId = :lotId
              AND h.status IN (2, 5)
              AND h.id <> :excludeHeaderId
              AND (lt.refType = 'source' OR lt.refType IS NULL OR lt.refType = '')
            """)
    BigDecimal sumPendingQuantity(
            @Param("companyId") Long companyId,
            @Param("lotId") Long lotId,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    // Cùng quy tắc tổng hợp cho caller cũ và workflow đọc trực tiếp từ cursor.
    String PENDING_QUANTITIES_BY_LOT = """
            SELECT lt.lotId, COALESCE(SUM(lt.quantity), 0)
            FROM LotTransaction lt
            JOIN InvHeader h ON h.id = lt.invHeaderId
            WHERE lt.companyId = :companyId
              AND lt.lotId IN :lotIds
              AND h.status IN (2, 5)
              AND h.id <> :excludeHeaderId
              AND (lt.refType = 'source' OR lt.refType IS NULL OR lt.refType = '')
            GROUP BY lt.lotId
            """;

    @Query(PENDING_QUANTITIES_BY_LOT)
    List<Object[]> sumPendingQuantities(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    /**
     * Caller phải có transaction và đóng stream; fetch theo lô 500 kết quả.
     */
    @Query(PENDING_QUANTITIES_BY_LOT)
    @QueryHints(
            @QueryHint(name = "org.hibernate.fetchSize", value = "500"))
    Stream<Object[]> streamSumPendingQuantities(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    /**
     * Chi tiết đúng các lượng được cộng khi kiểm tồn, chỉ tải khi validation thất bại.
     */
    @Query(value = """
            SELECT lt.lot_id, h.code, h.transaction, CAST(h.status AS TEXT),
                   SUM(lt.quantity), lt.unit
            FROM scm_inv_service.lot_transaction lt
            JOIN scm_inv_service.inv_header h
              ON h.id = lt.inv_header_id AND h.company_id = lt.company_id
            WHERE lt.company_id = :companyId AND lt.lot_id IN (:lotIds)
              AND h.status IN (2, 5) AND h.id <> :excludeHeaderId
              AND (lt.ref_type = 'source' OR lt.ref_type IS NULL OR lt.ref_type = '')
            GROUP BY lt.lot_id, h.code, h.transaction, h.status, lt.unit
            UNION ALL
            SELECT a.lot_id, r.code, r.type, a.state, SUM(a.remaining_quantity), l.unit
            FROM scm_inv_service.item_warehouse_allocation a
            LEFT JOIN scm_inv_service.wms_request_header r
              ON r.id = a.header_id AND r.company_id = a.company_id
            LEFT JOIN scm_inv_service.lot_master l
              ON l.id = a.lot_id AND l.company_id = a.company_id
            WHERE :includeRequestHolds = TRUE AND a.company_id = :companyId
              AND a.lot_id IN (:lotIds) AND a.type = 'REQ_TRANSFER'
              AND a.status = 1 AND a.state IN ('HOLD', 'CONFIRMED')
            GROUP BY a.lot_id, r.code, r.type, a.state, l.unit
            ORDER BY 1, 2, 4, 6
            """, nativeQuery = true)
    List<Object[]> findTransferAvailabilityConflicts(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("excludeHeaderId") Long excludeHeaderId,
            @Param("includeRequestHolds") boolean includeRequestHolds
    );

    /**
     * Trả về các lot đã từng xuất hiện trong bất kỳ giao dịch lot nào.
     *
     * <p>Đây là chốt an toàn khi hủy GR: chỉ cần lot đã được GI, điều chỉnh hoặc
     * điều chuyển thì không được hủy phiếu nhập đã tạo lot đó. Query cố ý không
     * phụ thuộc {@code invTransactionId}, {@code refType}, {@code refCode} hay
     * trạng thái. Vì vậy cả hai dòng SOURCE/TARGET của điều chuyển (không có
     * inv_transaction) vẫn được nhận diện là đã sử dụng lot.</p>
     */
    @Query("""
            SELECT DISTINCT lt.lotId
            FROM LotTransaction lt
            WHERE lt.companyId = :companyId
              AND lt.lotId IN :lotIds
            """)
    Set<Long> findUsedLotIds(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT lt
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                    LEFT JOIN Site site ON site.id = lt.siteId
                    LEFT JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                WHERE lt.companyId = :cid
                  AND (
                      (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR COALESCE(:keyword, '#') = '#')
                  )
                  AND (it.code = :itemCode OR :itemCode = '#')
                  AND (lm.code = :lotCode OR :lotCode = '#')
                  AND (lt.status = :status)
                ORDER BY lt.createDate ASC
            """)
    Page<LotTransaction> searchMobile(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("itemCode") String itemCode,
            @Param("lotCode") String lotCode,
            @Param("status") Integer status,
            Pageable pageable
    );
     */


    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT lt.refCode
            FROM LotTransaction lt
                LEFT JOIN Item it ON it.id = lt.itemId
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
            WHERE lt.companyId = :cid
              AND (
                  LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR COALESCE(:keyword, '#') = '#'
              )
              AND (it.code = :itemCode OR :itemCode = '#')
              AND (lm.code = :lotCode OR :lotCode = '#')
              AND (lt.status = :status OR :status = -1)
            GROUP BY lt.refCode
            ORDER BY MIN(lt.createDate) ASC
            """)
    Page<String> searchMobileRefCode(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("itemCode") String itemCode,
            @Param("lotCode") String lotCode,
            @Param("status") Integer status,
            Pageable pageable
    );
     */
    @Query("""
            SELECT lt.refCode
            FROM LotTransaction lt
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
            WHERE lt.companyId = :cid
              AND (
                  lt.itemId IN :keywordItemIds
                  OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR COALESCE(:keyword, '#') = '#'
              )
              AND (-1L IN :itemIds OR lt.itemId IN :itemIds)
              AND (lm.code = :lotCode OR :lotCode = '#')
              AND (lt.status = :status OR :status = -1)
            GROUP BY lt.refCode
            ORDER BY MIN(lt.createDate) ASC
            """)
    Page<String> searchMobileRefCode(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("keywordItemIds") Set<Long> keywordItemIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("lotCode") String lotCode,
            @Param("status") Integer status,
            Pageable pageable
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO(
                lt.transCode,
                lm.available,
                lt.quantity,
                lt.unitCost,
                lt.unit,
                warehouse.code,
                site.code,
                location.code,
                lt.warehouseId,
                lt.siteId,
                location.id,
                lt.refType,
                lt.refCode
            )
            FROM LotTransaction lt
                LEFT JOIN Item it ON it.id = lt.itemId
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                JOIN Site site ON site.id = lt.siteId
                JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
            WHERE lt.refCode IN (:refCodes)
            """)
    List<LotTransactionMobileDTO> findByRefCodeIn(
            @Param("refCodes") List<String> refCodes
    );
     */
    @Query("""
            SELECT NEW com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO(
                lt.transCode,
                lm.available,
                lt.quantity,
                lt.unitCost,
                lt.unit,
                lt.warehouseId,
                lt.siteId,
                lt.locationId,
                lt.refType,
                lt.refCode
            )
            FROM LotTransaction lt
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
            WHERE lt.companyId = :cid AND lt.refCode IN (:refCodes)
            """)
    List<LotTransactionMobileDTO> findByRefCodeIn(
            @Param("cid") Long cid, @Param("refCodes") List<String> refCodes
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT lt.refCode
            FROM LotTransaction lt
                LEFT JOIN Item it ON it.id = lt.itemId
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                JOIN InvHeader header ON header.id = lt.invHeaderId
            WHERE lt.companyId = :cid
              AND (
                  LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(header.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR COALESCE(:keyword, '#') = '#'
              )
              AND (lt.status = :status OR :status = -1)
            GROUP BY lt.refCode
            ORDER BY MIN(lt.createDate) ASC
            """)
    Page<String> searchTransferMobileRefCode(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
     */
    @Query("""
            SELECT lt.refCode
            FROM LotTransaction lt
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                JOIN InvHeader header ON header.id = lt.invHeaderId
            WHERE lt.companyId = :cid
              AND (
                  lt.itemId IN :keywordItemIds
                  OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(header.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR COALESCE(:keyword, '#') = '#'
              )
              AND (lt.status = :status OR :status = -1)
            GROUP BY lt.refCode
            ORDER BY MIN(lt.createDate) ASC
            """)
    Page<String> searchTransferMobileRefCode(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("keywordItemIds") Set<Long> keywordItemIds,
            @Param("status") Integer status,
            Pageable pageable
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO(
                lt.transCode,
                header.status,
                header.documentNo,
                header.documentDate,
                header.transDate,
                lt.createBy,
                header.totalAmount,
                lm.available,
                lt.quantity,
                lt.unitCost,
                lt.unit,
                warehouse.code,
                site.code,
                location.code,
                lt.warehouseId,
                lt.siteId,
                location.id,
                lt.refType,
                lt.refCode
            )
            FROM LotTransaction lt
                LEFT JOIN Item it ON it.id = lt.itemId
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                LEFT JOIN WarehouseLocation location ON location.id = lt.locationId
                JOIN Site site ON site.id = lt.siteId
                JOIN Warehouse warehouse ON warehouse.id = lt.warehouseId
                JOIN InvHeader header ON header.id = lt.invHeaderId
            WHERE lt.refCode IN (:refCodes)
            """)
    List<LotTransactionMobileDTO> findTransferByRefCodeIn(
            @Param("refCodes") List<String> refCodes
    );
     */
    @Query("""
            SELECT NEW com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO(
                lt.transCode,
                header.status,
                header.documentNo,
                header.documentDate,
                header.transDate,
                lt.createBy,
                header.totalAmount,
                lm.available,
                lt.quantity,
                lt.unitCost,
                lt.unit,
                lt.warehouseId,
                lt.siteId,
                lt.locationId,
                lt.refType,
                lt.refCode
            )
            FROM LotTransaction lt
                LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                JOIN InvHeader header ON header.id = lt.invHeaderId
            WHERE lt.companyId = :cid AND lt.refCode IN (:refCodes)
            """)
    List<LotTransactionMobileDTO> findTransferByRefCodeIn(
            @Param("cid") Long cid, @Param("refCodes") List<String> refCodes
    );


    /**
     * Lấy inbound/outbound SL+GT từ lot_transaction cho phiếu TRANSFER khác site.
     * <p>
     * Chỉ gọi với các inv_header_id của phiếu TRANSFER đã xác định là khác site
     * (COUNT(DISTINCT site_id) > 1 trong cùng 1 phiếu).
     * <p>
     * ref_type = 'source' → hàng xuất khỏi site đó (outbound)
     * ref_type = 'target' → hàng nhập vào site đó (inbound)
     * <p>
     * Kết quả: [item_id, site_id, inbound_qty, inbound_amt, outbound_qty, outbound_amt]
     */
    @Query(value = """
            SELECT
                lt.item_id,
                lt.site_id,
                SUM(CASE WHEN LOWER(lt.ref_type) = 'target'
                         THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS inbound_qty,
                SUM(CASE WHEN LOWER(lt.ref_type) = 'target'
                         THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS inbound_amt,
                SUM(CASE WHEN LOWER(lt.ref_type) = 'source'
                         THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS outbound_qty,
                SUM(CASE WHEN LOWER(lt.ref_type) = 'source'
                         THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS outbound_amt
            FROM scm_inv_service.lot_transaction lt
            WHERE lt.company_id = :companyId
              AND lt.status <> 0
              AND lt.inv_header_id IN (:headerIds)
            GROUP BY lt.item_id, lt.site_id
            """, nativeQuery = true)
    List<Object[]> findTransferDiffSiteInboundOutbound(
            @Param("companyId") Long companyId,
            @Param("headerIds") List<Long> headerIds
    );

    /**
     * Gộp gap [gapStart, fromDate) và period [fromDate, toDate) TRANSFER khác site vào 1 query.
     * CTE phát hiện header có COUNT(DISTINCT site_id) > 1, sau đó aggregate gap+period cùng lúc.
     * <p>
     * Kết quả: [item_id, site_id,
     * gap_inbound_qty, gap_inbound_amt, gap_outbound_qty, gap_outbound_amt,
     * period_inbound_qty, period_inbound_amt, period_outbound_qty, period_outbound_amt]
     */
    @Query(value = """
            WITH diff_site_headers AS (
                SELECT lt.inv_header_id
                FROM scm_inv_service.lot_transaction lt
                JOIN scm_inv_service.inv_header ih ON ih.id = lt.inv_header_id
                    AND ih.company_id = :companyId AND ih.status = 1
                    AND ih.trans_date >= :gapStart AND ih.trans_date < :toDate
                    AND ih.transaction IN (:transferTypes)
                WHERE lt.company_id = :companyId AND lt.status <> 0
                  AND (:itemIdsEmpty = true OR lt.item_id IN (:itemIds))
                  AND (:siteIdsEmpty = true OR lt.site_id IN (:siteIds))
                GROUP BY lt.inv_header_id
                HAVING COUNT(DISTINCT lt.site_id) > 1
            )
            SELECT
                lt.item_id,
                lt.site_id,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS gap_inbound_qty,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS gap_inbound_amt,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS gap_outbound_qty,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS gap_outbound_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS period_inbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS period_inbound_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS period_outbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS period_outbound_amt
            FROM scm_inv_service.lot_transaction lt
            JOIN scm_inv_service.inv_header ih ON ih.id = lt.inv_header_id
                AND ih.trans_date >= :gapStart AND ih.trans_date < :toDate
            WHERE lt.company_id = :companyId AND lt.status <> 0
              AND lt.inv_header_id IN (SELECT inv_header_id FROM diff_site_headers)
            GROUP BY lt.item_id, lt.site_id
            """, nativeQuery = true)
    List<Object[]> findTransferDiffSiteGapAndPeriod(
            @Param("companyId") Long companyId,
            @Param("gapStart") Instant gapStart,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("transferTypes") List<String> transferTypes
    );

    @Query(value = """
            SELECT
                lt.item_id,
                lt.site_id,
                lt.warehouse_id,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS gap_inbound_qty,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS gap_inbound_amt,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS gap_outbound_qty,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS gap_outbound_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS period_inbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'target' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS period_inbound_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.quantity, 0) ELSE 0 END) AS period_outbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND LOWER(lt.ref_type) = 'source' THEN COALESCE(lt.unit_cost * lt.quantity, 0) ELSE 0 END) AS period_outbound_amt
            FROM scm_inv_service.lot_transaction lt
            JOIN scm_inv_service.inv_header ih ON ih.id = lt.inv_header_id
                AND ih.company_id = :companyId AND ih.status = 1
                AND ih.trans_date >= :gapStart AND ih.trans_date < :toDate
                AND ih.transaction IN (:transferTypes)
                AND (ih.canceled IS NULL OR ih.canceled = FALSE)
                AND (ih.ref_type IS NULL OR ih.ref_type != 'DOCUMENT-CANCEL')
            WHERE lt.company_id = :companyId AND lt.status <> 0
              AND (:itemIdsEmpty = true OR lt.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR lt.site_id IN (:siteIds))
              AND (:warehouseIdsEmpty = true OR lt.warehouse_id IN (:warehouseIds))
            GROUP BY lt.item_id, lt.site_id, lt.warehouse_id
            """, nativeQuery = true)
    List<Object[]> findTransferWarehouseGapAndPeriod(
            @Param("companyId") Long companyId,
            @Param("gapStart") Instant gapStart,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty,
            @Param("transferTypes") List<String> transferTypes
    );


    /**
     * Tìm các inv_header_id của phiếu TRANSFER khác site trong khoảng thời gian.
     * Khác site = phiếu có COUNT(DISTINCT site_id) > 1 trong lot_transaction.
     * <p>
     * Kết quả: danh sách inv_header_id cần xử lý TRANSFER khác site.
     */
    @Query(value = """
            SELECT lt.inv_header_id
            FROM scm_inv_service.lot_transaction lt
            JOIN scm_inv_service.inv_header ih ON ih.id = lt.inv_header_id
                AND ih.company_id = :companyId AND ih.status = 1
                AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                AND ih.transaction IN (:transferTypes)
            WHERE lt.company_id = :companyId AND lt.status <> 0
              AND (:itemIdsEmpty = true OR lt.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR lt.site_id IN (:siteIds))
            GROUP BY lt.inv_header_id
            HAVING COUNT(DISTINCT lt.site_id) > 1
            """, nativeQuery = true)
    List<Long> findTransferDiffSiteHeaderIds(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("transferTypes") List<String> transferTypes
    );

    /**
     * Trả về từng dòng TRANSFER khác site trong khoảng [fromDate, toDate) cho stock card.
     * CTE phát hiện header có COUNT(DISTINCT site_id) > 1.
     * <p>
     * Kết quả: [item_id(0), site_id(1), action(2), command(3=INCREASE/DECREASE),
     * qty(4), amount(5), header_id(6), header_code(7), description(8), trans_date(9)]
     */
    @Query(value = """
            WITH diff_site_headers AS (
                SELECT lt.inv_header_id
                FROM scm_inv_service.lot_transaction lt
                JOIN scm_inv_service.inv_header ih ON ih.id = lt.inv_header_id
                    AND ih.company_id = :companyId AND ih.status = 1
                    AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                    AND ih.transaction IN (:transferTypes)
                    AND (ih.canceled IS NULL OR ih.canceled = FALSE)
                    AND (ih.ref_type IS NULL OR ih.ref_type != 'DOCUMENT-CANCEL')
                WHERE lt.company_id = :companyId
                GROUP BY lt.inv_header_id
                HAVING COUNT(DISTINCT lt.site_id) > 1
            )
            SELECT
                lt.item_id,
                lt.site_id,
                ih.transaction                                                        AS action,
                CASE WHEN lt.ref_type = 'target' THEN 'INCREASE' ELSE 'DECREASE' END AS command,
                lt.quantity,
                COALESCE(lt.unit_cost, 0) * lt.quantity                               AS amount,
                ih.id,
                ih.code,
                ih.description,
                ih.trans_date
            FROM scm_inv_service.lot_transaction lt
            JOIN scm_inv_service.inv_header ih ON ih.id = lt.inv_header_id
            WHERE lt.inv_header_id IN (SELECT inv_header_id FROM diff_site_headers)
              AND lt.company_id = :companyId
              AND lt.ref_type IN ('source', 'target')
              AND lt.item_id IN (:itemIds)
              AND (:siteIdsEmpty = true OR lt.site_id IN (:siteIds))
            ORDER BY lt.item_id, lt.site_id, ih.trans_date
            """, nativeQuery = true)
    List<Object[]> findTransferDiffSiteDetailRows(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("transferTypes") List<String> transferTypes
    );
}
