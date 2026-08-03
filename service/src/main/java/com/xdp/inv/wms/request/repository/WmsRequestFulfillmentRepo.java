package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsRequestFulfillmentRepo extends BaseRepo<WmsRequestFulfillment, Long> {

    Optional<WmsRequestFulfillment> findByCompanyIdAndId(
            Long companyId,
            Long id
    );

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndInvHeaderId(
            Long companyId, Long invHeaderId);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndRequestLineIdIn(
            Long companyId, Collection<Long> requestLineIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndTaskLineIdIn(
            Long companyId, Collection<Long> taskLineIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndInvTransactionIdIn(
            Long companyId, Collection<Long> invTransactionIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndLotTransactionIdIn(
            Long companyId, Collection<Long> lotTransactionIds);

    boolean existsByCompanyIdAndRequestHeaderIdAndStateIn(
            Long companyId, Long requestHeaderId, Set<String> states);
}
