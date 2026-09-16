package com.xdp.inv.repository;

import com.xdp.inv.model.CommonSyncErrorLog;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

@Repository
public interface CommonSyncErrorLogRepo extends BaseRepo<CommonSyncErrorLog, Long> {
}
