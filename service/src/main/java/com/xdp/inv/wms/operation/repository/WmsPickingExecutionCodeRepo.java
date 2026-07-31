package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.stream.Stream;

@Repository
public interface WmsPickingExecutionCodeRepo extends BaseRepo<WmsPickingExecutionCode, Long> {

    boolean existsByCompanyIdAndCodeTypeAndCodeInAndStateIn(
            Long companyId,
            String codeType,
            Collection<String> codes,
            Collection<String> states
    );

    Stream<WmsPickingExecutionCode> streamAllByCompanyIdAndExecutionIdIn(
            Long companyId,
            Collection<Long> executionIds
    );
}
