package com.xdp.inv.repository;

import com.xdp.inv.model.ItemStandardCostHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemStandardCostHistoryRepo extends BaseRepo<ItemStandardCostHistory, Long> {

    List<ItemStandardCostHistory> findAllByCompanyIdAndItemIdOrderByCreateDateDescIdDesc(
            Long companyId,
            Long itemId
    );
}
