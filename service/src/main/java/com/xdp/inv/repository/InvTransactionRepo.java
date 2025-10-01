package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.WarehouseTransactionStatsDTO;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.repo.BaseRepo;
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

    Stream<InvTransaction> findByCompanyIdAndInvHeader(Long cid, Long invHeaderId);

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

    @Query("SELECT trans.id as id, trans.itemId as itemId,trans.invHeader as invHeader, i.name as itemName, i.code as itemCode, trans.fromSite as fromSite ," +
            " trans.fromWarehouse as fromWarehouse, trans.toSite as toSite, trans.toWarehouse as toWarehouse, " +
            " trans.quantity as quantity, trans.totalAmount as totalAmount, trans.unitCost as unitCost, trans.unit as unit " +
            " FROM InvTransaction trans inner join Item i on i.id=trans.itemId  " +
            "    WHERE i.companyId = :companyId and trans.invHeader = :headerId" +
            "    ORDER BY trans.createDate DESC ")
    List<ItemTransactionResponse> getByHeader(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId);


    @Query("SELECT trans.id as id, trans.itemId as itemId,trans.invHeader as invHeader, i.name as itemName, i.code as itemCode, trans.fromSite as fromSite ," +
            " trans.fromWarehouse as fromWarehouse, trans.toSite as toSite, trans.toWarehouse as toWarehouse, " +
            " trans.quantity as quantity, trans.totalAmount as totalAmount, trans.unitCost as unitCost, trans.unit as unit " +
            " FROM InvTransaction trans inner join Item i on i.id=trans.itemId  " +
            "    WHERE i.companyId = :companyId and trans.invHeader in :headerIds" +
            "    ORDER BY trans.createDate DESC ")
    Stream<ItemTransactionResponse> getByHeaders(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds);


    @Query("SELECT trans.id as id, trans.itemId as itemId,trans.invHeader as invHeader, i.name as itemName, i.code as itemCode, trans.fromSite as fromSite ," +
            " trans.fromWarehouse as fromWarehouse, trans.toSite as toSite, trans.toWarehouse as toWarehouse, " +
            " trans.quantity as quantity, trans.totalAmount as totalAmount, trans.unitCost as unitCost, trans.unit as unit," +
            " trans.createBy as createBy,trans.createDate as createDate,trans.modifiedDate as modifiedDate, trans.updateBy as updateBy " +
            " FROM InvTransaction trans inner join Item i on i.id=trans.itemId  " +
            "    WHERE trans.companyId = :companyId " +
            "       AND trans.invHeader = :invHeader " +
            "       AND (trans.itemCode  LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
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
                trans.id, trans.code, header.type, trans.invHeader, trans.itemId, trans.itemCode,
                it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.fromSite, trans.fromWarehouse, trans.toSite, trans.toWarehouse, trans.lotId,
                trans.quantity, trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeader
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND (
                    trans.invHeader = :invHeader
                    OR trans.status = 1
                  )
              AND trans.fromWarehouse IN :warehouseIds
              AND trans.fromSite IN :siteIds
              AND trans.itemId IN :itemIds
            ORDER BY trans.createDate DESC
            """)
    List<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeader") Long invHeader,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.invHeader, trans.itemId, trans.itemCode,
                it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.fromSite, trans.fromWarehouse, trans.toSite, trans.toWarehouse, trans.lotId,
                trans.quantity, trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeader
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND trans.invHeader = :invHeader
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeader") Long invHeader
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.invHeader, trans.itemId, trans.itemCode,
                it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.fromSite, trans.fromWarehouse, trans.toSite, trans.toWarehouse, trans.lotId,
                trans.quantity, trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeader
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

    void deleteByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    /**
     * Find transactions by warehouse for statistics
     */
    @Query("SELECT t FROM InvTransaction t " +
           "WHERE t.companyId = :companyId " +
           "AND t.fromWarehouse = :warehouseId " +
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
           "AND t.fromSite = :siteId " +
           "AND t.fromWarehouse = :warehouseId " +
           "AND ((cast(:fromDate as timestamp) is null)   OR t.createDate >= :fromDate) " +
           "AND ((cast(:toDate as timestamp) is null )  OR t.createDate <= :toDate) " +
           "ORDER BY t.createDate DESC")
    List<InvTransaction> findByCompanyIdAndSiteAndWarehouse(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Get aggregated statistics by warehouse
     */
    @Query("SELECT " +
           "t.fromWarehouse as warehouseId, " +
           "t.fromSite as siteId, " +
           "t.itemId as itemId, " +
           "SUM(CASE WHEN t.quantity > 0 THEN t.quantity ELSE 0 END) as totalInQuantity, " +
           "SUM(CASE WHEN t.quantity < 0 THEN ABS(t.quantity) ELSE 0 END) as totalOutQuantity, " +
           "SUM(CASE WHEN t.quantity > 0 THEN t.totalAmount ELSE 0 END) as totalInAmount, " +
           "SUM(CASE WHEN t.quantity < 0 THEN t.totalAmount ELSE 0 END) as totalOutAmount, " +
           "COUNT(t.id) as transactionCount " +
           "FROM InvTransaction t " +
           "WHERE t.companyId = :companyId " +
           "AND t.fromWarehouse = :warehouseId " +
           "AND (:fromDate IS NULL OR t.createDate >= :fromDate) " +
           "AND (:toDate IS NULL OR t.createDate <= :toDate) " +
           "GROUP BY t.fromWarehouse, t.fromSite, t.itemId")
    List<Object[]> getWarehouseStatistics(
            @Param("companyId") Long companyId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Get warehouse transaction statistics with InvHeader information
     * Returns only necessary data for statistics calculation
     */
    @Query("SELECT NEW com.xdp.inv.dto.response.WarehouseTransactionStatsDTO(" +
           "t.id, t.code, t.invHeader, t.itemId, t.itemCode, " +
           "t.fromSite, t.fromWarehouse, t.toSite, t.toWarehouse, " +
           "t.quantity, t.unit, t.unitCost, t.totalAmount, t.state, " +
           "h.period, h.transaction, h.transCode, h.type, h.transDate, " +
           "t.createDate, t.status, t.companyId, t.createBy, t.updateBy" +
           ") " +
           "FROM InvTransaction t " +
           "INNER JOIN InvHeader h ON h.id = t.invHeader " +
           "WHERE t.companyId = :companyId " +
           "AND t.fromSite = :siteId " +
           "AND t.fromWarehouse = :warehouseId " +
           "AND ((cast(:fromDate as timestamp) is null) OR t.createDate >= :fromDate) " +
           "AND ((cast(:toDate as timestamp) is null) OR t.createDate <= :toDate) " +
           "ORDER BY t.createDate DESC")
    List<WarehouseTransactionStatsDTO> getWarehouseTransactionStats(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Get warehouse transaction statistics by period
     */
    @Query("SELECT NEW com.xdp.inv.dto.response.WarehouseTransactionStatsDTO(" +
           "t.id, t.code, t.invHeader, t.itemId, t.itemCode, " +
           "t.fromSite, t.fromWarehouse, t.toSite, t.toWarehouse, " +
           "t.quantity, t.unit, t.unitCost, t.totalAmount, t.state, " +
           "h.period, h.transaction, h.transCode, h.type, h.transDate, " +
           "t.createDate, t.status, t.companyId, t.createBy, t.updateBy" +
           ") " +
           "FROM InvTransaction t " +
           "INNER JOIN InvHeader h ON h.id = t.invHeader  " +
           "WHERE t.companyId = :companyId " +
           "AND t.fromSite = :siteId " +
           "AND t.fromWarehouse = :warehouseId " +
           "AND h.period = :period " +
           "ORDER BY t.createDate DESC")
    Stream<WarehouseTransactionStatsDTO> getWarehouseTransactionStatsByPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);

    /**
     * Get aggregated warehouse statistics by period with InvHeader data
     */
    @Query("SELECT " +
           "h.period as period, " +
           "t.fromWarehouse as warehouseId, " +
           "t.fromSite as siteId, " +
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
           "INNER JOIN InvHeader h ON h.id = t.invHeader " +
           "WHERE t.companyId = :companyId " +
           "AND t.fromSite = :siteId " +
           "AND t.fromWarehouse = :warehouseId " +
           "AND h.period = :period " +
           "GROUP BY h.period, t.fromWarehouse, t.fromSite, t.itemId, h.transaction, h.transCode, h.type")
    List<Object[]> getAggregatedWarehouseStatsByPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);

    @Query("""
            SELECT COALESCE(SUM(t.totalAmount), 0)
            FROM InvTransaction t
            WHERE t.companyId = :cid
              AND t.invHeader = :headerId
              AND (-1 = :ignoreId OR t.id <> :ignoreId)
            """)
    Double sumTotalAmount(@Param("cid") Long companyId,
                          @Param("headerId") Long headerId,
                          @Param("ignoreId") Long ignoreId);

}
