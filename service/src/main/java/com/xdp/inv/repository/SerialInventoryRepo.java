package com.xdp.inv.repository;

import com.xdp.inv.model.SerialInventory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SerialInventoryRepo extends BaseRepo<SerialInventory, Long> {
    Optional<SerialInventory> findBySerialId(Long serialId);

    List<SerialInventory> findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndState(
            Long companyId,
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            String state
    );

    List<SerialInventory> findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndStateOrderByIdAsc(
            Long companyId,
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            String state,
            Pageable pageable);
}
