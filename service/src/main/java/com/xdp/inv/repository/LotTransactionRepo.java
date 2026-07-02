package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface LotTransactionRepo extends BaseRepo<LotTransaction, Long> {

    Stream<LotTransaction> findByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    Stream<LotTransaction> findByCompanyIdAndInvTransactionIdIn(Long cid, Set<Long> invTransactionIds);

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id, lt.invHeaderId, lt.invTransactionId, lm.code,
                    it.code, it.name, it.pricingMethod, it.unit,
                    lt.siteCode, lt.warehouseCode, lt.locationCode, lt.locationType, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, it.standardCost, lt.unitCost, lt.unitCostAtTime, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.code = lt.itemCode
                    LEFT JOIN LotMaster lm ON lm.code = lt.lotCode
                WHERE lt.companyId = :cid
                  AND (
                      (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR COALESCE(:keyword, '#') = '#')
                  )
                  AND (lt.invHeaderId = :invHeaderId)
                  AND (lt.itemCode = :itemCode OR :itemCode = '#')
                  AND (lt.lotCode = :lotCode OR :lotCode = '#')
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

    @Query("""
                SELECT lt
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.code = lt.itemCode
                    LEFT JOIN LotMaster lm ON lm.code = lt.lotCode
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

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                     lt.id, lt.invHeaderId, lt.invTransactionId, lm.code,
                     it.code, it.name, it.pricingMethod, it.unit,
                     lt.siteCode, lt.warehouseCode,
                     COALESCE(lt.locationCode, lm.locationCode),
                     COALESCE(lt.locationType, lm.locationType),
                     lt.refCode, lt.refType, lt.unit,
                     lt.quantity, it.standardCost, lt.unitCost, lt.unitCostAtTime,
                     lt.transCode, lt.expiredDate, lt.reason, lt.action,
                     invt.adjustDiffAmount, invt.totalAmount,
                     lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                     lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN InvTransaction invt ON invt.id = lt.invTransactionId
                    LEFT JOIN Item it ON it.code = lt.itemCode
                    LEFT JOIN LotMaster lm ON lm.code = lt.lotCode
                WHERE lt.companyId = :cid
                    AND (lt.invHeaderId = :invHeaderId)
                ORDER BY lt.createDate DESC
            """)
    Stream<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id, lt.invHeaderId, lt.invTransactionId, lm.code,
                    it.code, it.name, it.pricingMethod, it.unit,
                    lt.siteCode, lt.warehouseCode, lt.locationCode, lt.locationType, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, it.standardCost, lt.unitCost, lt.unitCostAtTime, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.code = lt.itemCode
                    LEFT JOIN LotMaster lm ON lm.code = lt.lotCode
                WHERE lt.companyId = :cid
                    AND (lt.invTransactionId IN :invTransactionIds)
                ORDER BY lt.createDate DESC
            """)
    Stream<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.lotCode, lt.unit, lt.itemCode, lt.siteCode, lt.warehouseCode, lt.quantity
                )
                FROM LotTransaction lt
                WHERE lt.companyId = :cid
                  AND (lt.invTransactionId IN :invTransactionIds)
                  AND lt.status = 5
            """)
    List<LotTransactionDTO> findLotTransactions(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.lotCode, lt.invTransactionId, lt.unit, lt.itemCode, lt.siteCode, lt.warehouseCode, lt.quantity
                )
                FROM LotTransaction lt
                JOIN InvTransaction t
                    ON t.id = lt.invTransactionId
                JOIN InvHeader h
                    ON h.id = t.invHeaderId
                WHERE lt.companyId = :cid
                  AND lt.lotCode IN :lotCodes
                  AND h.status = 1
            """)
    Stream<LotTransactionDTO> findTransactionByLotCodes(
            @Param("cid") Long cid,
            @Param("lotCodes") Set<String> lotCodes
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.LotTransactionDTO(
                    lt.id, lt.invHeaderId, lt.invTransactionId, lm.code,
                    it.code, it.name, it.pricingMethod, it.unit,
                    lt.siteCode, lt.warehouseCode, lt.locationCode, lt.locationType, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, it.standardCost, lt.unitCost, lt.unitCostAtTime, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.code = lt.itemCode
                    LEFT JOIN LotMaster lm ON lm.code = lt.lotCode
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
                SELECT la.lotCode, SUM(la.quantity)
                FROM LotTransaction la
                WHERE la.companyId = :companyId
                  AND la.invTransactionId IN :invTransactionIds
                  AND la.status = 5
                GROUP BY la.lotCode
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
    @Query("""
                SELECT
                    lot.code            AS lotCode,
                    lot.available       AS quantity,
                    la.unit             AS unit,
                    item.pricingMethod  AS pricingMethod,
                    CASE
                        WHEN item.pricingMethod = 'AVERAGE'
                            THEN COALESCE(is.averageCost, la.unitCostAtTime)
                        ELSE la.unitCostAtTime
                    END                 AS unitCost,
                    la.quantity         AS pick,
                    la.expiredDate      AS expiredDate
                FROM LotTransaction la
                    INNER JOIN InvHeader ih ON ih.id = la.invHeaderId
                    INNER JOIN LotMaster lot ON la.lotCode = lot.code
                    INNER JOIN Item item ON la.itemCode = item.code
                    LEFT JOIN ItemSite is
                        ON is.itemCode = la.itemCode
                        AND is.companyId = la.companyId
                        AND (:isCompany = TRUE OR is.siteCode = la.siteCode)
                WHERE la.companyId = :companyId
                  AND la.invTransactionId = :invTransactionId
                  AND la.itemCode = :itemCode
                  AND la.warehouseCode = :warehouseCode
                  AND la.status = 5
            """)
    List<PickItem> findReservedByItemAndWarehouseV2(
            @Param("companyId") Long companyId,
            @Param("invTransactionId") Long invTransactionId,
            @Param("itemCode") String itemCode,
            @Param("warehouseCode") String warehouseCode,
            @Param("isCompany") Boolean isCompany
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

    @Query("""
                SELECT lt
                FROM LotTransaction lt
                JOIN InvHeader h ON h.id = lt.invHeaderId
                WHERE h.status = 1
                  AND h.transDate BETWEEN :fromDate AND :toDate
                  AND h.companyId = :cid
                  AND lt.refCode IS NOT NULL
            """)    List<LotTransaction> findAllByPeriod(@Param("cid") Long cid,
                                                        @Param("fromDate") Instant fromDate,
                                                        @Param("toDate") Instant toDate);

    @Query("""
            SELECT COALESCE(SUM(lt.quantity), 0)
            FROM LotTransaction lt
            JOIN InvHeader h ON h.id = lt.invHeaderId
            WHERE lt.companyId = :companyId
              AND lt.lotCode = :lotCode
              AND h.status IN (2, 5)
              AND h.id <> :excludeHeaderId
              AND (lt.refType = 'source' OR lt.refType IS NULL OR lt.refType = '')
            """)
    BigDecimal sumPendingQuantity(
            @Param("companyId") Long companyId,
            @Param("lotCode") String lotCode,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    @Query("""
            SELECT lt.lotCode, COALESCE(SUM(lt.quantity), 0)
            FROM LotTransaction lt
            JOIN InvHeader h ON h.id = lt.invHeaderId
            WHERE lt.companyId = :companyId
              AND lt.lotCode IN :lotCodes
              AND h.status IN (2, 5)
              AND h.id <> :excludeHeaderId
              AND (lt.refType = 'source' OR lt.refType IS NULL OR lt.refType = '')
            GROUP BY lt.lotCode
            """)
    List<Object[]> sumPendingQuantities(
            @Param("companyId") Long companyId,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("excludeHeaderId") Long excludeHeaderId
    );
}