package com.xdp.inv.repository;

import com.xdp.inv.model.InvAccounting;
import com.xdp.lib.repo.BaseRepo;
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

    List<InvAccounting> findByCompanyIdAndInvTransactionId(Long companyId, Long invTransactionId);

    @Query("SELECT acc FROM InvAccounting acc WHERE acc.companyId= :companyId AND acc.invTransactionId = :invTransactionId")
    Stream<InvAccounting> findByHash(@Param("companyId") Long companyId,
                                     @Param("invTransactionId") Long invTransactionId);

    @Query("""
            SELECT acc FROM InvAccounting acc
            WHERE acc.companyId = :companyId
              AND (acc.invTransactionId IN :invTransactionIds)
              AND acc.status = 1
            """)
    Stream<InvAccounting> getInvAccounting(
            @Param("companyId") Long companyId,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    void deleteByCompanyIdAndInvTransactionIdIn(Long cid, Set<Long> invTransactionIds);

}
