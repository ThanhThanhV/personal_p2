package com.xdp.inv.repository;

import com.xdp.inv.model.LotMaster;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface LotMasterRepo extends BaseRepo<LotMaster, Long> {

    @Modifying
    @Query("delete LotMaster lot where lot.companyId= :companyId and lot.invTransactionId in" +
            " (select tran.id from ItemTransaction tran where tran.companyId= :companyId and tran.invHeader = :headerId)")
    public void deleteByHeaderId(@Param("companyId") Long companyId,@Param("headerId") Long headerId);

}
