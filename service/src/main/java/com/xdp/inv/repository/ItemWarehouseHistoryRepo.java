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

    @Deprecated
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO(
                iwh.id, iwh.itemWarehouseId, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId,
                wh.code, wh.name,
                lc.code, lc.type, lc.name, site.code, item.code,
                iwh.invHeaderId, iwh.invTransactionId, iwh.lotTransactionId, iwh.unit, iwh.transDate,
                iwh.quantity, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                iwh.cancelled, iwh.week, iwh.action, iwh.command, iwh.oldData,
                iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                iwh.updateBy, iwh.version, iwh.status
            )
            FROM ItemWarehouseHistory iwh
            LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
            LEFT JOIN WarehouseLocation lc ON lc.id = iwh.locationId
            JOIN Site site ON site.id = iwh.siteId
            JOIN Item item ON item.id = iwh.itemId
            WHERE iwh.companyId = :companyId
              AND (site.code IN :siteCodes)
              AND (wh.code IN :warehouseCodes)
              AND (item.code IN :itemCodes)
              AND (iwh.unit IN :units)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouseHistoryDTO> getItemWareHouseHistoryDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("units") Set<String> units
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO(
                iwh.id, iwh.itemWarehouseId, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId,
                wh.code, wh.name,
                lc.code, lc.type, lc.name, site.code, item.code,
                iwh.invHeaderId, iwh.invTransactionId, iwh.lotTransactionId, iwh.unit, iwh.transDate,
                iwh.quantity, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                iwh.cancelled, iwh.week, iwh.action, iwh.command, iwh.oldData,
                iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                iwh.updateBy, iwh.version, iwh.status
            )
            FROM ItemWarehouseHistory iwh
            LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId AND wh.companyId = :companyId
            LEFT JOIN WarehouseLocation lc ON lc.id = iwh.locationId AND lc.companyId = :companyId
            JOIN Site site ON site.id = iwh.siteId
            JOIN Item item ON item.id = iwh.itemId
            WHERE iwh.companyId   = :companyId
              AND (site.code IN :siteCodes)
              AND (wh.code IN :warehouseCodes)
              AND (item.code IN :itemCodes)
              AND (iwh.unit IN :units)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouseHistoryDTO> getItemWareHouseHistoryDTOsByCode(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("units") Set<String> units
    );

}
