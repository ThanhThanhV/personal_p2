package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PricingRunResponse;
import com.xdp.inv.model.PricingRun;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PricingRunRepo extends BaseRepo<PricingRun, Long> {

    Optional<PricingRun> findTopByPeriodAndCompanyId(String period, Long companyId);

    Optional<PricingRun> findByIdAndCompanyId(Long id, Long companyId);

    @Query("""
    SELECT NEW com.xdp.inv.dto.response.PricingRunResponse(
        pr.id,
        pr.pricingConfigId,
        pr.period,
        pr.state,
        pr.triggerType,
        pr.failureType,
        pr.startedAt,
        pr.finishedAt,
        pr.durationMs,
        pr.totalTransactions,
        pr.failedTransactions,
        pr.runBy,
        pr.errorMessage
    )
    FROM PricingRun pr
    WHERE pr.companyId = :companyId
    """)
    Page<PricingRunResponse> findByCompanyId(
            @Param("companyId") Long companyId,
            Pageable pageable
    );

}
