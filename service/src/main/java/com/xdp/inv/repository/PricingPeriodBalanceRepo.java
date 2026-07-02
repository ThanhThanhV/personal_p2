package com.xdp.inv.repository;

import com.xdp.inv.dto.filter.PricingBalanceFilter;
import com.xdp.inv.dto.response.PricingBalanceResponse;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PricingPeriodBalanceRepo extends BaseRepo<PricingPeriodBalance, Long> {

    List<PricingPeriodBalance> findByCompanyIdAndPeriod(Long companyId, String period);

    List<PricingPeriodBalance> findByPricingConfigIdAndPeriodAndCompanyId(
            Long pricingConfigId,
            String period,
            Long companyId
    );

    @Query("""
    SELECT NEW com.xdp.inv.dto.response.PricingBalanceResponse(
        pb.id,
        pb.pricingConfigId,
        pb.pricingMethod,
        pb.period,
        pb.itemCode,
        pb.siteCode,
        pb.warehouseCode,
        pb.lotCode,
        pb.unit,
        pb.openingQty,
        pb.openingAmount,
        pb.receiptQty,
        pb.receiptAmount,
        pb.issueQty,
        pb.issueAmount,
        pb.averageCost,
        pb.closingQty,
        pb.closingAmount,
        pb.transferInQty,
        pb.transferInAmount,
        pb.transferOutQty,
        pb.transferOutAmount
    )
    FROM PricingPeriodBalance pb
    WHERE pb.companyId = :companyId
      AND pb.pricingRunId = :pricingRunId
      AND COALESCE(:#{#filter.itemCode}, pb.itemCode) = pb.itemCode
    """)
    Page<PricingBalanceResponse> findByPricingRunIdAndCompanyId(
            @Param("pricingRunId") Long pricingRunId,
            @Param("companyId") Long companyId,
            @Param("filter") PricingBalanceFilter filter,
            Pageable pageable);
}
