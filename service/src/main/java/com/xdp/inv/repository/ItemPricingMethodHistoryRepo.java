package com.xdp.inv.repository;

import com.xdp.inv.model.ItemPricingMethodHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface ItemPricingMethodHistoryRepo extends BaseRepo<ItemPricingMethodHistory, Long> {

    Optional<ItemPricingMethodHistory> findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(
            Long companyId,
            Long itemId
    );

    @Query("""
            SELECT history
            FROM ItemPricingMethodHistory history
            WHERE history.companyId = :companyId
              AND history.itemId = :itemId
              AND history.effectiveFrom <= :effectiveDate
              AND (history.effectiveTo IS NULL OR :effectiveDate < history.effectiveTo)
            """)
    Optional<ItemPricingMethodHistory> findEffective(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("effectiveDate") LocalDate effectiveDate
    );

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(:lockKey, 0))", nativeQuery = true)
    void acquireHistoryLock(@Param("lockKey") String lockKey);
}
