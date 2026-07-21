package com.xdp.inv.repository;

import com.xdp.inv.model.AverageUpdateHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

@Repository
public interface AverageUpdateHistoryRepo  extends BaseRepo<AverageUpdateHistory, Long> {
}
