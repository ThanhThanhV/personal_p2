package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.model.WmsOutboundVariance;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.stream.Stream;

@Repository
public interface WmsOutboundVarianceRepo
        extends BaseRepo<WmsOutboundVariance, Long> {

    Optional<WmsOutboundVariance> findByCompanyIdAndId(
            Long companyId,
            Long id
    );

    boolean existsByCompanyIdAndFulfillmentIdAndState(
            Long companyId,
            Long fulfillmentId,
            String state
    );

    Stream<WmsOutboundVariance> streamAllByCompanyIdAndRequestHeaderIdOrderByCreateDateDesc(
            Long companyId,
            Long requestHeaderId
    );

    Stream<WmsOutboundVariance> streamAllByCompanyIdAndFulfillmentIdIn(
            Long companyId,
            Collection<Long> fulfillmentIds
    );
}
