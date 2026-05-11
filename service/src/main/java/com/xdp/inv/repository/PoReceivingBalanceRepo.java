package com.xdp.inv.repository;

import com.xdp.inv.model.PoReceivingBalance;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface PoReceivingBalanceRepo extends BaseRepo<PoReceivingBalance, Long> {

    Stream<PoReceivingBalance> findByCompanyIdAndPoTransactionIdIn(
            Long cid,
            Set<Long> poTransactionIds
    );

}
