package com.xdp.inv.repository;

import com.xdp.inv.model.ItemStandardCostHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ItemStandardCostHistoryRepo extends BaseRepo<ItemStandardCostHistory, Long> {

    List<ItemStandardCostHistory> findAllByCompanyIdAndItemIdOrderByCreateDateDescIdDesc(
            Long companyId,
            Long itemId
    );
}
