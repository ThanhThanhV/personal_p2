package com.xdp.inv.repository;

import com.xdp.inv.model.InvAccounting;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InvAccountingRepo extends BaseRepo<InvAccounting, Long> {

    Optional<InvAccounting> findByCompanyIdAndId(Long companyId, Long id);

    List<InvAccounting> findByCompanyIdAndItemTransactionId(Long companyId, Long itemTransactionId);

}
