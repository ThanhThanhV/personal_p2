package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.stream.Stream;

@Repository
public interface WmsPickingIssueLinkRepo extends BaseRepo<WmsPickingIssueLink, Long> {

    Stream<WmsPickingIssueLink> streamAllByCompanyIdAndPickingExecutionIdIn(
            Long companyId,
            Collection<Long> pickingExecutionIds
    );

    Stream<WmsPickingIssueLink> streamAllByCompanyIdAndInvHeaderId(
            Long companyId,
            Long invHeaderId
    );
}
