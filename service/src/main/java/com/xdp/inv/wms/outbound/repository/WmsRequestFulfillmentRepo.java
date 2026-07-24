package com.xdp.inv.wms.outbound.repository;

import com.xdp.inv.wms.outbound.model.WmsRequestFulfillment;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsRequestFulfillmentRepo extends BaseRepo<WmsRequestFulfillment, Long> {

    List<WmsRequestFulfillment> findAllByCompanyIdAndInvHeaderId(Long companyId, Long invHeaderId);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndInvHeaderId(
            Long companyId, Long invHeaderId);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndRequestLineIdIn(
            Long companyId, Collection<Long> requestLineIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndInvTransactionIdIn(
            Long companyId, Collection<Long> invTransactionIds);

    boolean existsByCompanyIdAndRequestHeaderIdAndStateIn(
            Long companyId, Long requestHeaderId, Set<String> states);

}
