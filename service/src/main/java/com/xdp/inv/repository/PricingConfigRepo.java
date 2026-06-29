package com.xdp.inv.repository;

import com.xdp.inv.dto.filter.PricingConfigFilter;
import com.xdp.inv.model.PricingConfig;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PricingConfigRepo extends BaseRepo<PricingConfig, Long> {

    Optional<PricingConfig> findByPeriodAndCompanyId(String period, Long companyId);

    Optional<PricingConfig> findByCompanyIdAndId(Long companyId, Long pricingConfigId);

    List<PricingConfig> findByStatusAndCompanyIdAndPeriod(Integer status, Long companyId, String period);

    @Query("UPDATE PricingConfig p SET p.status = 0 where p.companyId = :cid")
    void deleteAllByCompanyId(@Param("companyId") Long cid);

    @Query("""
            SELECT NEW com.xdp.inv.model.PricingConfig(
            p.id,
            p.configType,
            p.period,
            p.effectiveFrom,
            p.effectiveTo)
            FROM PricingConfig p
            WHERE p.configType = :cid
            AND (:#{#filter.period} IS NULL OR p.period = :#{#filter.period})
            ORDER BY p.createDate DESC
            """)
    Page<PricingConfig> search(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("filter") PricingConfigFilter filter,
            Pageable pageable
    );
}
