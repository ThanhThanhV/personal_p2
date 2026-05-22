package com.xdp.inv.repository;

import com.xdp.inv.model.ItemWarehouseHistory;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ItemWarehouseHistoryRepo extends BaseRepo<ItemWarehouseHistory, Long> {

    Optional<ItemWarehouseHistory> findByCompanyIdAndId(Long companyId, Long id);

    List<ItemWarehouseHistory> findByCompanyId(Long companyId);

    List<ItemWarehouseHistory> findByCompanyIdAndIdIn(Long companyId, List<Long> ids);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO(
                iwh.id, iwh.itemWarehouseId, iwh.warehouseId, wh.code, wh.name,
                iwh.locationId, lc.code, lc.type, lc.name, iwh.siteId, iwh.itemId,
                iwh.invHeaderId, iwh.invTransactionId, iwh.lotTransactionId, iwh.unit, iwh.transDate,
                iwh.quantity, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                iwh.cancelled, iwh.week, iwh.action, iwh.command, iwh.oldData,
                iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                iwh.updateBy, iwh.version, iwh.status
            )
            FROM ItemWarehouseHistory iwh
            LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
            LEFT JOIN Warehouse lc ON lc.id = iwh.locationId
            WHERE iwh.companyId   = :companyId
              AND (iwh.siteId IN :siteIds)
              AND (iwh.warehouseId IN :warehouseIds)
              AND (iwh.itemId IN :itemIds)
              AND (iwh.unit IN :units)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouseHistoryDTO> getItemWareHouseHistoryDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units
    );

}