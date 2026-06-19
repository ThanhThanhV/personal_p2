package com.xdp.inv.repository;

import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PricingPeriodBalanceRepo extends BaseRepo<PricingPeriodBalance, Long> {

    List<PricingPeriodBalance> findByPricingConfigIdAndPeriodAndCompanyId(
            Long pricingConfigId,
            String period,
            Long companyId
    );

    List<PricingPeriodBalance> findByPricingConfigIdAndPeriodAndStatus(
            Long pricingConfigId,
            String period,
            Integer status
    );
}
