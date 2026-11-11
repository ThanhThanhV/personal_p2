package com.xdp.inv.repository;

import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemExchangeHistoryRepo extends BaseRepo<ItemExchangeHistory, Long> {

    Page<ItemExchangeHistory> findByCompanyIdAndItemExchangeId(
            Long companyId, Long itemExchangeId, Pageable pageable);

    List<ItemExchangeHistory> findAllByCompanyIdAndItemExchangeIdOrderByCreateDateDescIdDesc(
            Long companyId, Long itemExchangeId);
}
