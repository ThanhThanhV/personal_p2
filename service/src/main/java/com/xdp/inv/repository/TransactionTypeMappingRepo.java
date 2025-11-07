package com.xdp.inv.repository;

import com.xdp.inv.model.TransactionTypeMapping;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

@Repository
public interface TransactionTypeMappingRepo extends BaseRepo<TransactionTypeMapping, Long> {

}