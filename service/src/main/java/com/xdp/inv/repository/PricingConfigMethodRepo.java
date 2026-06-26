package com.xdp.inv.repository;

import com.xdp.inv.model.PricingConfigMethod;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface PricingConfigMethodRepo extends BaseRepo<PricingConfigMethod, Long> {

    List<PricingConfigMethod> findByPricingConfigIdIn(Collection<Long> configIds);

    void deleteByPricingConfigId(Long pricingConfigId);
}
