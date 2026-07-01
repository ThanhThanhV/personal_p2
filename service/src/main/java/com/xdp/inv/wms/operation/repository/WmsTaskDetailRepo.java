package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WmsTaskDetailRepo extends BaseRepo<WmsTaskDetail, Long> {

    Optional<WmsTaskDetail> findByCompanyIdAndId(Long cid, Long id);

    List<WmsTaskDetail> findByCompanyIdAndTaskId(Long cid, Long taskId);
}
