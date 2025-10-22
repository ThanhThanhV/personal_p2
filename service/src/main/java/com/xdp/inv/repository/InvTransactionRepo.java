package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.WarehouseTransactionStatsDTO;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvTransactionRepo extends BaseRepo<InvTransaction, Long> {

    Optional<InvTransaction> findByCompanyIdAndId(Long cid, Long id);

    List<InvTransaction> findByCompanyIdAndItemId(Long cid, Long itemId);

    List<InvTransaction> findByCompanyIdAndState(Long cid, String state);

    Stream<InvTransaction> findByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    @Query("SELECT i FROM InvTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (i.itemCode LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<InvTransaction> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM InvTransaction i WHERE i.companyId = :companyId and i.code in :codes")
    Stream<InvTransaction> getByCodes(@Param("companyId") Long companyId, @Param("codes") Set<String> codes);

    @Query("""
                SELECT
                    trans.id AS id,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.itemId AS itemId,
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.zone AS zone,
                    whz.name AS zoneName,
                    trans.shelf AS shelf,
                    whs.name AS shelfName,
                    trans.location AS location,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit
                FROM InvTransaction trans
                    INNER JOIN Item i ON i.id = trans.itemId
                    INNER JOIN Warehouse whz ON whz.code = trans.zone
                    INNER JOIN Warehouse whs ON whs.code = trans.shelf
                WHERE i.companyId = :companyId
                  AND trans.invHeaderId = :invHeaderId
                ORDER BY trans.createDate DESC
            """)
    Stream<ItemTransactionResponse> getByInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId
    );

    @Query("""
                SELECT
                    trans.id AS id,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.itemId AS itemId,
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.zone AS zone,
                    trans.shelf AS shelf,
                    trans.location AS location,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit
                FROM InvTransaction trans
                INNER JOIN Item i ON i.id = trans.itemId
                WHERE i.companyId = :companyId
                  AND trans.invHeaderId IN :headerIds
                ORDER BY trans.createDate DESC
            """)
    Stream<ItemTransactionResponse> getByHeaders(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds
    );

    @Query("""
                SELECT
                    trans.id AS id,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.itemId AS itemId,
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.zone AS zone,
                    trans.shelf AS shelf,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.createBy AS createBy,
                    trans.createDate AS createDate,
                    trans.modifiedDate AS modifiedDate,
                    trans.updateBy AS updateBy
                FROM InvTransaction trans
                INNER JOIN Item i ON i.id = trans.itemId
                WHERE trans.companyId = :companyId
                  AND trans.invHeaderId = :invHeader
                  AND (trans.itemCode LIKE CONCAT('%', :keyword, '%') OR :keyword = '#')
                  AND (-1 = :status OR i.status = :status)
                ORDER BY trans.createDate DESC
            """)
    Page<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeader") Long invHeader,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM InvTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.itemId = :itemId " +
            "       AND (i.itemCode  LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<InvTransaction> findByCompanyIdAndItemId(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.invHeaderId, trans.lotId,
                trans.itemId, trans.itemCode, it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.siteId, trans.warehouseId, trans.zone, trans.shelf, trans.location, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND (
                    trans.invHeaderId = :invHeaderId
                    OR trans.status = 1
                  )
              AND (trans.warehouseId IN :warehouseIds)
              AND (trans.siteId IN :siteIds)
              AND (trans.itemId IN :itemIds)
            ORDER BY trans.createDate DESC
            """)
    List<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.invHeaderId, trans.lotId,
                trans.itemId, trans.itemCode, it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.siteId, trans.warehouseId, trans.zone, trans.shelf, trans.location, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND trans.invHeaderId = :invHeaderId
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.invHeaderId, trans.lotId,
                trans.itemId, trans.itemCode, it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.siteId, trans.warehouseId, trans.zone, trans.shelf, trans.location, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Item it ON it.id = trans.itemId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND (trans.id IN :ids)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query("""
            SELECT it
            FROM InvTransaction it
            WHERE it.companyId = :companyId
              AND (it.invHeaderId= :invHeaderId)
              AND (-1 IN :ignoreIds OR it.id NOT IN :ignoreIds)
            """)
    Stream<InvTransaction> getInvTransactionBy(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    void deleteByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    /**
     * Find transactions by warehouse for statistics
     */
    @Query("SELECT t FROM InvTransaction t " +
            "WHERE t.companyId = :companyId " +
            "AND (t.warehouseId = :warehouseId) " +
            "AND (:fromDate IS NULL OR t.createDate >= :fromDate) " +
            "AND (:toDate IS NULL OR t.createDate <= :toDate) " +
            "ORDER BY t.createDate DESC")
    List<InvTransaction> findByCompanyIdAndFromWarehouse(
            @Param("companyId") Long companyId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Find transactions by warehouse and site for statistics
     */
    @Query("SELECT t FROM InvTransaction t " +
            "WHERE t.companyId = :companyId " +
            "AND t.siteId = :siteId " +
            "AND t.warehouseId = :warehouseId " +
            "AND ((cast(:fromDate as timestamp) is null)   OR t.createDate >= :fromDate) " +
            "AND ((cast(:toDate as timestamp) is null )  OR t.createDate <= :toDate) " +
            "ORDER BY t.createDate DESC")
    List<InvTransaction> findByCompanyIdAndSiteAndWarehouse(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate
    );

    /**
     * Get aggregated statistics by warehouse
     */
    @Query("SELECT " +
            "t.warehouseId as warehouseId, " +
            "t.siteId as siteId, " +
            "t.itemId as itemId, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.quantity ELSE 0 END) as totalInQuantity, " +
            "SUM(CASE WHEN t.quantity < 0 THEN ABS(t.quantity) ELSE 0 END) as totalOutQuantity, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.totalAmount ELSE 0 END) as totalInAmount, " +
            "SUM(CASE WHEN t.quantity < 0 THEN t.totalAmount ELSE 0 END) as totalOutAmount, " +
            "COUNT(t.id) as transactionCount " +
            "FROM InvTransaction t " +
            "WHERE t.companyId = :companyId " +
            "AND t.warehouseId = :warehouseId " +
            "AND (:fromDate IS NULL OR t.createDate >= :fromDate) " +
            "AND (:toDate IS NULL OR t.createDate <= :toDate) " +
            "GROUP BY t.warehouseId, t.siteId, t.itemId")
    List<Object[]> getWarehouseStatistics(
            @Param("companyId") Long companyId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Get warehouse transaction statistics with InvHeader information
     * Returns only necessary data for statistics calculation
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.WarehouseTransactionStatsDTO(
                    t.id, t.code, t.refId, t.refCode, t.invHeaderId, t.itemId, t.itemCode, t.siteId, t.warehouseId,
                    t.zone, t.shelf, t.location, t.quantity, t.unit, t.unitCost, t.totalAmount, t.state, h.period, h.transaction,
                    h.transCode, h.type, h.transDate,
                    t.createDate, t.status, t.companyId, t.createBy, t.updateBy
                )
                FROM InvTransaction t
                INNER JOIN InvHeader h ON h.id = t.invHeaderId
                WHERE t.companyId = :companyId
                  AND (t.siteId = :siteId)
                  AND (t.warehouseId = :warehouseId)
                  AND ((CAST(:fromDate AS timestamp) IS NULL) OR t.createDate >= :fromDate)
                  AND ((CAST(:toDate AS timestamp) IS NULL) OR t.createDate <= :toDate)
                ORDER BY t.createDate DESC
            """)
    List<WarehouseTransactionStatsDTO> getWarehouseTransactionStats(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate
    );

    /**
     * Get warehouse transaction statistics by period
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.WarehouseTransactionStatsDTO(
                    t.id, t.code, t.refId, t.refCode, t.invHeaderId, t.itemId, t.itemCode, t.siteId, t.warehouseId,
                    t.zone, t.shelf, t.location, t.quantity, t.unit, t.unitCost, t.totalAmount, t.state, h.period, h.transaction,
                    h.transCode, h.type, h.transDate,
                    t.createDate, t.status, t.companyId, t.createBy, t.updateBy
                )
                FROM InvTransaction t
                INNER JOIN InvHeader h ON h.id = t.invHeaderId
                WHERE t.companyId = :companyId
                  AND (t.siteId = :siteId)
                  AND (t.warehouseId = :warehouseId)
                  AND (h.period = :period)
                ORDER BY t.createDate DESC
            """)
    Stream<WarehouseTransactionStatsDTO> getWarehouseTransactionStatsByPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period
    );

    /**
     * Get aggregated warehouse statistics by period with InvHeader data
     */
    @Query("SELECT " +
            "h.period as period, " +
            "t.warehouseId as warehouseId, " +
            "t.siteId as siteId, " +
            "t.itemId as itemId, " +
            "h.transaction as transactionType, " +
            "h.transCode as transCode, " +
            "h.type as type, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.quantity ELSE 0 END) as totalInQuantity, " +
            "SUM(CASE WHEN t.quantity < 0 THEN ABS(t.quantity) ELSE 0 END) as totalOutQuantity, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.totalAmount ELSE 0 END) as totalInAmount, " +
            "SUM(CASE WHEN t.quantity < 0 THEN t.totalAmount ELSE 0 END) as totalOutAmount, " +
            "COUNT(t.id) as transactionCount " +
            "FROM InvTransaction t " +
            "INNER JOIN InvHeader h ON h.id = t.invHeaderId " +
            "WHERE t.companyId = :companyId " +
            "AND t.siteId = :siteId " +
            "AND t.warehouseId = :warehouseId " +
            "AND h.period = :period " +
            "GROUP BY h.period, t.warehouseId, t.siteId, t.itemId, h.transaction, h.transCode, h.type")
    List<Object[]> getAggregatedWarehouseStatsByPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);

    @Query("""
            SELECT COALESCE(SUM(t.totalAmount), 0)
            FROM InvTransaction t
            WHERE t.companyId = :cid
              AND t.invHeaderId = :invHeaderId
              AND (-1 = :ignoreId OR t.id <> :ignoreId)
            """)
    Double sumTotalAmount(@Param("cid") Long companyId,
                          @Param("invHeaderId") Long invHeaderId,
                          @Param("ignoreId") Long ignoreId);

}
