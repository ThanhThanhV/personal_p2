package com.xdp.inv.repository;

import com.xdp.inv.model.CoElement;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CoElementRepo extends BaseRepo<CoElement, Long> {
    List<CoElement> findByCompanyIdAndInvAccountingIdIn(Long companyId, List<Long> invAccountingIds);
    void deleteByIdIn(List<Long> ids);
}
