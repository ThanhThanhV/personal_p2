package com.xdp.inv.repository;

import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ItemExchangeHistoryRepo extends BaseRepo<ItemExchangeHistory, Long> {
    List<ItemExchangeHistory> findAllByCompanyIdAndItemExchangeIdOrderByCreateDateDescIdDesc(
            Long companyId, Long itemExchangeId);
}
