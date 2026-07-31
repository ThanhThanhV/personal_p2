package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsTransferExecutionRepo
        extends BaseRepo<WmsTransferExecution, Long> {

    Optional<WmsTransferExecution> findByCompanyIdAndIdempotencyKey(
            Long companyId,
            String idempotencyKey
    );

    Stream<WmsTransferExecution> streamAllByCompanyIdAndIdempotencyKeyIn(
            Long companyId,
            Collection<String> idempotencyKeys
    );

    Stream<WmsTransferExecution> streamAllByCompanyIdAndInvHeaderIdAndStateIn(
            Long companyId,
            Long invHeaderId,
            Set<String> states
    );

    Stream<WmsTransferExecution> streamAllByCompanyIdAndInvHeaderId(
            Long companyId,
            Long invHeaderId
    );
}
