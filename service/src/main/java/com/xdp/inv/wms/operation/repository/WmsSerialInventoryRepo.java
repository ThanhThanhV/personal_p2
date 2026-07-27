package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsSerialInventory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WmsSerialInventoryRepo extends BaseRepo<WmsSerialInventory, Long> {
    Optional<WmsSerialInventory> findBySerialId(Long serialId);
}
