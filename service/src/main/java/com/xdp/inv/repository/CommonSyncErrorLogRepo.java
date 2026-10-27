package com.xdp.inv.repository;

import com.xdp.inv.model.CommonSyncErrorLog;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface CommonSyncErrorLogRepo extends BaseRepo<CommonSyncErrorLog, Long> {

    /** Callback sau commit cần transaction mới để log lỗi thực sự được commit. */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    <S extends CommonSyncErrorLog> List<S> saveAll(Iterable<S> entities);
}
