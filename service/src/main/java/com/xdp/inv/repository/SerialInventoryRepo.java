package com.xdp.inv.repository;

import com.xdp.inv.model.SerialInventory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SerialInventoryRepo extends BaseRepo<SerialInventory, Long> {

    Optional<SerialInventory> findByCompanyIdAndSerialId(Long companyId, Long serialId);

    List<SerialInventory> findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
            Long companyId,
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            String state);
}
