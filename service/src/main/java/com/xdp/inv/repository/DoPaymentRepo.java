package com.xdp.inv.repository;

import com.xdp.inv.model.pos.DoPayment;
import com.xdp.lib.repo.BaseRepo;

import java.util.Collection;
import java.util.List;

public interface DoPaymentRepo extends BaseRepo<DoPayment, Long> {

    List<DoPayment> findByCompanyIdAndDoId(Long companyId, Long doId);

    List<DoPayment> findByCompanyIdAndDoIdIn(Long companyId, Collection<Long> doIds);
}
