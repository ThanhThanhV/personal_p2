package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsInvTransactionSerial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WmsInvTransactionSerialRepo extends BaseRepo<WmsInvTransactionSerial, Long> {

    List<WmsInvTransactionSerial> findByCompanyIdAndTransactionIdAndState(Long companyId,
                                                                          Long transactionId,
                                                                          String state);

    boolean existsByTransactionIdAndSerialId(Long transactionId, Long serialId);

    List<WmsInvTransactionSerial> findAllByTransactionId(Long transactionId);

}