package com.xdp.inv.repository;

import com.xdp.inv.model.InvAccounting;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvAccountingRepo extends BaseRepo<InvAccounting, Long> {

    Optional<InvAccounting> findByCompanyIdAndId(Long companyId, Long id);

    List<InvAccounting> findByCompanyIdAndItemTransactionId(Long companyId, Long itemTransactionId);

    @Query("select acc from InvAccounting acc where acc.companyId= :companyId and acc.itemTransactionId= :itemTransactionId")
    Stream<InvAccounting> findByHash(@Param("companyId") Long companyId,
                                     @Param("itemTransactionId") Long itemTransactionId);

    void deleteByCompanyIdAndItemTransactionIdIn(Long cid, Set<Long> invTransactionIds);

}
