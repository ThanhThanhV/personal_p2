package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.model.WmsOutboundAmendmentLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.stream.Stream;

@Repository
public interface WmsOutboundAmendmentLineRepo
        extends BaseRepo<WmsOutboundAmendmentLine, Long> {

    Stream<WmsOutboundAmendmentLine> streamAllByCompanyIdAndAmendmentId(
            Long companyId,
            Long amendmentId
    );

    Stream<WmsOutboundAmendmentLine> streamAllByCompanyIdAndAmendmentIdIn(
            Long companyId,
            Collection<Long> amendmentIds
    );
}
