package com.xdp.inv.repository;

import com.xdp.inv.model.PricingConfig;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PricingConfigRepo extends BaseRepo<PricingConfig, Long> {

    List<PricingConfig> findByStatus(Integer status);
}
