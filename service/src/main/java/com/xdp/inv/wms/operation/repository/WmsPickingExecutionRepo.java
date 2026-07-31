package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsPickingExecutionRepo extends BaseRepo<WmsPickingExecution, Long> {

    boolean existsByCompanyIdAndIdempotencyKeyIn(Long companyId, Collection<String> idempotencyKeys);

    Stream<WmsPickingExecution> streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
            Long companyId,
            Collection<Long> invTransactionIds,
            Set<String> states
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndInvHeaderIdAndStateIn(
            Long companyId,
            Long invHeaderId,
            Set<String> states
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndLotIdInAndStateIn(
            Long companyId,
            Collection<Long> lotIds,
            Set<String> states
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndRequestLineIdInAndStateIn(
            Long companyId,
            Collection<Long> requestLineIds,
            Set<String> states
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndIdIn(
            Long companyId,
            Collection<Long> ids
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndItemIdInAndStateIn(
            Long companyId,
            Collection<Long> itemIds,
            Set<String> states
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndTaskLineIdIn(
            Long companyId,
            Collection<Long> taskLineIds
    );

    Stream<WmsPickingExecution> streamAllByCompanyIdAndTaskIdInAndStateIn(
            Long companyId,
            Collection<Long> taskIds,
            Set<String> states
    );
}
