package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.model.WmsOutboundAmendment;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.stream.Stream;

@Repository
public interface WmsOutboundAmendmentRepo
        extends BaseRepo<WmsOutboundAmendment, Long> {

    Optional<WmsOutboundAmendment> findByCompanyIdAndId(
            Long companyId,
            Long id
    );

    boolean existsByCompanyIdAndRequestHeaderIdAndState(
            Long companyId,
            Long requestHeaderId,
            String state
    );

    @Query("""
            SELECT COALESCE(MAX(amendment.versionNo), 0)
            FROM WmsOutboundAmendment amendment
            WHERE amendment.companyId = :companyId
              AND amendment.requestHeaderId = :requestHeaderId
            """)
    Integer findMaxVersionNo(
            @Param("companyId") Long companyId,
            @Param("requestHeaderId") Long requestHeaderId
    );

    Stream<WmsOutboundAmendment> streamAllByCompanyIdAndRequestHeaderIdOrderByVersionNoDesc(
            Long companyId,
            Long requestHeaderId
    );
}
