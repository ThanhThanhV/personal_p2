package com.xdp.inv.repository;

import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface InvTransactionSerialRepo extends BaseRepo<InvTransactionSerial, Long> {

    boolean existsByTransactionIdAndSerialId(Long transactionId, Long serialId);

    List<InvTransactionSerial> findAllByTransactionId(Long transactionId);

}
