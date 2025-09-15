package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;

@Repository
public interface LotActionRepo extends BaseRepo<LotTransaction, Long> {

    /**
     * Tìm tất cả LotAction theo invHeader và trạng thái PICK
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.invHeader = :invHeaderId AND la.status = :status")
    List<LotTransaction> findByInvHeaderAndPickStatus(@Param("companyId") Long companyId,
                                                      @Param("invHeaderId") Long invHeaderId,
                                                      @Param("status") Integer status);

    /**
     * Tìm tất cả LotAction theo lotId và trạng thái PICK
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.lotId = :lotId AND la.status = :status")
    List<LotTransaction> findByLotIdAndPickStatus(@Param("companyId") Long companyId,
                                                  @Param("lotId") Long lotId,
                                                  @Param("status") Integer status);

    /**
     * Tìm tất cả LotAction đã hết hạn (pickExpiredDate < now)
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.status = 0  AND la.expiredDate < :now")
    List<LotTransaction> findExpiredReservedActions(@Param("companyId") Long companyId, @Param("now") Date now);

    /**
     * Tìm tất cả LotAction theo invHeader và invTransactionId với trạng thái RESERVED
     */
    @Query("SELECT la FROM LotTransaction la WHERE la.companyId = :companyId AND la.invHeader = :invHeaderId AND la.invTransactionId = :invTransactionId AND la.status = 5")
    List<LotTransaction> findByInvHeaderAndInvTransactionId(@Param("companyId") Long companyId,
                                                           @Param("invHeaderId") Long invHeaderId,
                                                           @Param("invTransactionId") Long invTransactionId);

    /**
     * Tìm tất cả LotAction theo itemId và warehouseId với trạng thái RESERVED
     */
    @Query("SELECT la.lotId as lotId, lot.code as lotCode,lot.quantity as quantity, " +
            "      la.unit as unit, la.unitCost as unitCost, la.quantity as pick,la.expiredDate as expiredDate" +
            " FROM LotTransaction la inner join LotMaster lot on la.lotId=lot.id " +
            " WHERE la.companyId = :companyId and la.invTransactionId= :invTransactionId AND la.itemId = :itemId AND la.warehouseId = :warehouseId AND la.status = 5")
    List<PickItem> findReservedByItemAndWarehouse(@Param("companyId") Long companyId,
                                                  @Param("invTransactionId") Long invTransactionId,
                                                  @Param("itemId") Long itemId,
                                                  @Param("warehouseId") Long warehouseId);





    /**
     * Tính tổng số lượng đã reserve cho lot
     */
    @Query("SELECT COALESCE(SUM(la.quantity), 0) FROM LotTransaction la WHERE la.companyId = :companyId AND la.lotId = :lotId AND la.status = 5")
    Double getTotalReservedQuantity(@Param("companyId") Long companyId, @Param("lotId") Long lotId);

    /**
     * Tính tổng số lượng đã reserve cho item và warehouse
     */
    @Query("SELECT COALESCE(SUM(la.quantity), 0) FROM LotTransaction la WHERE la.companyId = :companyId AND la.itemId = :itemId AND la.warehouseId = :warehouseId AND la.status = 5")
    Double getTotalReservedQuantityByItemAndWarehouse(@Param("companyId") Long companyId, 
                                                     @Param("itemId") Long itemId, 
                                                     @Param("warehouseId") Long warehouseId);
}
