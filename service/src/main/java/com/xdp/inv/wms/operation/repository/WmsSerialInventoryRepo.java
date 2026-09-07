/*
package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsSerialInventory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WmsSerialInventoryRepo extends BaseRepo<WmsSerialInventory, Long> {
    Optional<WmsSerialInventory> findBySerialId(Long serialId);

    List<WmsSerialInventory> findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndState(
            Long companyId,
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            String state
    );

    List<WmsSerialInventory> findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndStateOrderByIdAsc(
            Long companyId,
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            String state,
            Pageable pageable);
}
*/
