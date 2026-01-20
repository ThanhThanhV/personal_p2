package com.xdp.inv.repository;

import com.xdp.inv.model.WarehouseSummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface WarehouseSummaryRepo extends JpaRepository<WarehouseSummary, Long> {
    Optional<WarehouseSummary> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndMonth(Long companyId, Long siteId, Long warehouseId, Long itemId, String month);
    List<WarehouseSummary> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndMonthIn(Long companyId, Long siteId, Long warehouseId, Long itemId, Set<String> months);

    @Query("""
               SELECT ws
                 FROM WarehouseSummary ws
                  WHERE ws.companyId = :companyId
                   AND (ws.siteId IN :siteIds)
                   AND (ws.warehouseId IN :warehouseIds)
                   AND (ws.itemId IN :itemIds)
                   AND (ws.month IN :months)
            """)
    List<WarehouseSummary> getByIn(@Param("companyId") Long companyId,
                                   @Param("siteIds") Set<Long> siteIds,
                                   @Param("warehouseIds") Set<Long> warehouseIds,
                                   @Param("itemIds") Set<Long> itemIds,
                                   @Param("months") List<String> months);
}
