package com.xdp.inv.repository;

import com.xdp.inv.model.SerialInventory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface SerialInventoryRepo extends BaseRepo<SerialInventory, Long> {

    Optional<SerialInventory> findByCompanyIdAndSerialId(Long companyId, Long serialId);

    List<SerialInventory> findByCompanyIdAndSerialIdIn(Long companyId, Set<Long> serialIds);

}
