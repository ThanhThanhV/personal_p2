package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface LotMasterRepo extends BaseRepo<LotMaster, Long> {

    @Modifying
    @Query("delete LotMaster lot where lot.companyId= :companyId and lot.invTransactionId in" +
            " (select tran.id from InvTransaction tran where tran.companyId= :companyId and tran.invHeader = :headerId)")
    public void deleteByHeaderId(@Param("companyId") Long companyId, @Param("headerId") Long headerId);

    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id in :ids")
    Stream<LotMaster> getAllLotBy(@Param("companyId") Long companyId, @Param("ids") Set<Long> ids);

    @Query("select lot.itemId as itemId,item.pricingMethod as pricingMethod, lot.itemCode as itemCode," +
            " lot.available as available,lot.warehouseId as warehouseId,lot.unit as unit," +
            " lot.siteId as siteId,lot.transCode as transCode,lot.type as type, lot.unitCost as unitCost " +
            " from LotMaster lot inner join Item item on lot.itemId=item.id " +
            " where lot.companyId = :companyId and lot.siteId= :siteId and lot.warehouseId= :warehouseId and lot.status=1 " +
            " order by lot.receiverDate desc")
    Stream<LotWarehouseStatistic> getAllLotActive(@Param("companyId") Long companyId,
                                                  @Param("siteId") Long siteId,
                                                  @Param("warehouseId") Long warehouseId);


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
    @Query("SELECT " +
            "   lot.id as id, lot.code as code, lot.itemCode as itemCode, " +
            "   item.name as itemName, lot.itemId as itemId, " +
            "   lot.receiverDate as receiverDate, lot.siteId as siteId, lot.warehouseId as warehouseId, " +
            "   lot.expiredDate as expiredDate, lot.quantity as quantity, " +
            "   lot.available as available,lot.totalAmount as totalAmount,lot.unit as unit, lot.unitCost as unitCost, lot.status as status " +
            "FROM LotMaster lot " +
            "INNER JOIN InvTransaction tran ON tran.id = lot.invTransactionId " +
            "LEFT JOIN Item item ON item.id = lot.itemId " +
            "WHERE lot.companyId = :companyId AND tran.invHeader = :invHeaderId " +
            " AND ('#' = :code OR lot.code LIKE CONCAT('%', :code, '%'))" +
            " AND ('#' = :itemCode OR lot.itemCode LIKE CONCAT('%', :itemCode, '%'))" +
            " and  (cast(:fromExpired as timestamp) is null  or lot.expiredDate >= :fromExpired ) " +
            " and  (cast(:toExpired as timestamp) is null or lot.expiredDate <= :toExpired)" +
            " AND (-1 = :status OR lot.status = :status)" +
            "ORDER BY lot.createDate DESC")
    Page<LotMasterResponse> findAllByInvHeader(@Param("companyId") Long companyId,
                                               @Param("invHeaderId") Long invHeaderId,
                                               @Param("code") String code,
                                               @Param("itemCode") String itemCode,
                                               @Param("fromExpired") Date fromExpired,
                                               @Param("toExpired") Date toExpired,
                                               @Param("status") Integer status,
                                               Pageable pageable);

    /**
     * Tìm kiếm lot theo warehouse theo paging với bộ lọc tùy chọn
     */
    @Query("SELECT " +
            "   lot.id as id, lot.code as code, lot.itemCode as itemCode, " +
            "   item.name as itemName, lot.itemId as itemId, " +
            "   lot.receiverDate as receiverDate, lot.siteId as siteId, lot.warehouseId as warehouseId, " +
            "   lot.expiredDate as expiredDate, lot.quantity as quantity, lot.unit AS unit, " +
            "   lot.available as available,lot.totalAmount as totalAmount,lot.unitCost as unitCost, lot.status as status " +
            "FROM LotMaster lot " +
            "LEFT JOIN Item item ON item.id = lot.itemId " +
            "WHERE lot.companyId = :companyId " +
            " AND (-1 = :siteId OR lot.siteId = :siteId)" +
            " AND (-1 = :warehouseId OR lot.warehouseId = :warehouseId)" +
            " AND ('#' = :code OR lot.code LIKE CONCAT('%', :code, '%'))" +
            " AND ('#' = :itemCode OR lot.itemCode LIKE CONCAT('%', :itemCode, '%'))" +
            " and  (cast(:fromExpired as timestamp) is null  or lot.expiredDate >= :fromExpired ) " +
            " and  (cast(:toExpired as timestamp) is null or lot.expiredDate <= :toExpired)" +
            " AND (-1 = :status OR lot.status = :status)" +
            "ORDER BY lot.createDate DESC")
    Page<LotMasterResponse> findByWarehouse(@Param("companyId") Long companyId,
                                            @Param("siteId") Long siteId,
                                            @Param("warehouseId") Long warehouseId,
                                            @Param("code") String code,
                                            @Param("itemCode") String itemCode,
                                            @Param("fromExpired") Date fromExpired,
                                            @Param("toExpired") Date toExpired,
                                            @Param("status") Integer status,
                                            Pageable pageable);

    /**
     * Tìm tất cả lot theo invHeader với status
     */
    @Query("select lot from LotMaster lot " +
            "inner join InvTransaction tran on tran.id = lot.invTransactionId " +
            "where lot.companyId = :companyId and tran.invHeader = :invHeaderId " +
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
            "where lot.companyId = :companyId and tran.invHeader = :invHeaderId")
    Long countByInvHeader(@Param("companyId") Long companyId, @Param("invHeaderId") Long invHeaderId);

    /**
     * Tìm tất cả item transaction với thông tin item và invHeader để tạo lot
     * Join với bảng Item và InvHeader để lấy thông tin cần thiết
     */
    @Query("SELECT " +
            "   trans.id as id, trans.code as code, trans.invHeader as invHeader, header.transCode as transCode,header.type as type, " +
            "   trans.itemId as itemId, item.code as itemCode, trans.toSite as toSiteId, trans.toWarehouse as toWarehouseId," +
            "   trans.fromSite as fromSiteId,trans.fromWarehouse as fromWarehouseId,null as siteId, null as warehouseId, " +
            "   trans.quantity as quantity, trans.unit as unit, trans.unitCost as cost, trans.totalAmount as totalAmount, " +
            "   trans.state as state, item.name as itemName, item.description as itemDescription, " +
            "   item.shelfLife as shelfLife, item.unit as itemUnit, header.transDate as transDate, " +
            "   header.invoiceNo as invoiceNo,item.unit as baseUnit, header.code as invHeaderCode " +
            "FROM InvTransaction trans " +
            "INNER JOIN Item item ON item.id = trans.itemId " +
            "INNER JOIN InvHeader header ON header.id = trans.invHeader " +
            "WHERE trans.companyId = :companyId " +
            "  AND trans.invHeader = :invHeader " +
            "  AND trans.status = 1 " +
            "  AND item.status = 1 " +
            "ORDER BY trans.createDate DESC")
    List<LotMasterRequest> findItemTransactionsWithItemForLot(
            @Param("companyId") Long companyId,
            @Param("invHeader") Long invHeader);

    /**
     * Tìm tất cả lot theo siteId và warehouseId
     */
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


    /**
     * Tìm tất cả lot audit
     */

    default List<LotMaster> findLotByAudit(Long companyId, Long siteId, Long warehouseId, Long auditId) {
        return findByCompanyIdAndSiteIdAndWarehouseId(companyId, siteId, warehouseId, auditId, ApplicationConstants.ENTITY_ACTIVE);
    }

    /**
     * Tìm tất cả lot theo itemId và warehouseId
     */
    @Query("SELECT lot.id as id,lot.unit as unit, lot.unitCost as unitCost, lot.code as code, lot.available as available " +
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

    /**
     * Tìm tất cả lot khả dụng cho phân bổ
     */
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

    /**
     * Tìm tất cả lot khả dụng cho phân bổ theo FEFO (expiredDate ASC)
     */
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

    @Query("""
            SELECT lot
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
                AND lot.itemId IN :itemIds
                AND lot.warehouseId IN :warehouseIds
                AND lot.siteId IN :siteIds
                AND lot.status = 1
                AND lot.available > 0
            ORDER BY lot.createDate ASC
            """)
    Stream<LotMaster> findDataBy(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.LotMasterDTO(
                    lot.id, lot.code, lot.transCode, lot.type, lot.invHeader, lot.invTransactionId,
                    lot.index, lot.itemCode, lot.itemId, lot.siteId, lot.warehouseId, lot.receiverDate,
                    lot.expiredDate, lot.quantity, lot.available, lot.unit, lot.unitCost, lot.totalAmount,
                    lot.companyId, lot.createDate, lot.createBy, lot.modifiedDate,
                    lot.updateBy, lot.version, lot.status
                )
            FROM LotMaster lot
            WHERE lot.companyId = :companyId
                AND (-1L IN :lotIds OR lot.id IN :lotIds)
                AND lot.itemId IN :itemIds
                AND lot.warehouseId IN :warehouseIds
                AND lot.siteId IN :siteIds
                AND lot.status = :status
                AND lot.available > 0
            ORDER BY lot.expiredDate ASC
            """)
    Stream<LotMasterDTO> findDataForAdjustLot(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );

}
