package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsSerial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WmsSerialRepo extends BaseRepo<WmsSerial, Long> {

    Optional<WmsSerial> findByCompanyIdAndSerialCode(Long companyId, String serialCode);

}