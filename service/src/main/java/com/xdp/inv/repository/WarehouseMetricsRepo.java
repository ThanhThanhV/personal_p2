/*
package com.xdp.inv.repository;

import com.xdp.inv.model.WarehouseMetrics;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WarehouseMetricsRepo extends BaseRepo<WarehouseMetrics, Long> {
    
    Optional<WarehouseMetrics> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndPeriodAndTypeAndScope(
            Long companyId, Long siteId, Long warehouseId, Long itemId, 
            String period, String type, String scope);
    
    List<WarehouseMetrics> findByCompanyIdAndSiteIdAndWarehouseIdAndPeriodAndType(
            Long companyId, Long siteId, Long warehouseId, String period, String type);
    
    List<WarehouseMetrics> findByCompanyIdAndSiteIdAndWarehouseIdAndPeriod(
            Long companyId, Long siteId, Long warehouseId, String period);
    
    List<WarehouseMetrics> findByCompanyIdAndSiteIdAndPeriod(
            Long companyId, Long siteId, String period);
    
    @Query("SELECT wm FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.warehouseId = :warehouseId " +
           "AND wm.period = :period " +
           "AND wm.type = :type " +
           "ORDER BY wm.itemId")
    List<WarehouseMetrics> findMetricsByWarehouseAndType(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period,
            @Param("type") String type);
    
    @Query("SELECT wm FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.warehouseId = :warehouseId " +
           "AND wm.period = :period " +
           "ORDER BY wm.type, wm.itemId")
    List<WarehouseMetrics> findMetricsByWarehouse(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);
    
    @Query("SELECT wm FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.period = :period " +
           "ORDER BY wm.warehouseId, wm.type, wm.itemId")
    List<WarehouseMetrics> findMetricsBySite(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("period") String period);
    
    @Query("SELECT wm.type as type, SUM(wm.quantity) as totalQuantity, SUM(wm.cost) as totalCost " +
           "FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.warehouseId = :warehouseId " +
           "AND wm.period = :period " +
           "GROUP BY wm.type")
    List<Object[]> getAggregatedMetricsByType(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);
    
    // Cumulative queries
    List<WarehouseMetrics> findByCompanyIdAndSiteIdAndWarehouseIdAndPeriodAndScope(
            Long companyId, Long siteId, Long warehouseId, String period, String scope);
    
    @Query("SELECT wm FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.warehouseId = :warehouseId " +
           "AND wm.period IN :periods " +
           "AND wm.scope = :scope " +
           "ORDER BY wm.period, wm.itemId, wm.type")
    List<WarehouseMetrics> findCumulativeMetricsByPeriods(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("periods") List<String> periods,
            @Param("scope") String scope);
    
    @Query("SELECT wm FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.warehouseId = :warehouseId " +
           "AND wm.period >= :startPeriod " +
           "AND wm.period <= :endPeriod " +
           "AND wm.scope = :scope " +
           "ORDER BY wm.period, wm.itemId, wm.type")
    List<WarehouseMetrics> findCumulativeMetricsByPeriodRange(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("startPeriod") String startPeriod,
            @Param("endPeriod") String endPeriod,
            @Param("scope") String scope);
    
    @Query("SELECT wm FROM WarehouseMetrics wm " +
           "WHERE wm.companyId = :companyId " +
           "AND wm.siteId = :siteId " +
           "AND wm.warehouseId = :warehouseId " +
           "AND wm.itemId = :itemId " +
           "AND wm.period IN :periods " +
           "ORDER BY wm.period")
    List<WarehouseMetrics> findMetricsByItemAndPeriods(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("itemId") Long itemId,
            @Param("periods") List<String> periods);
}
*/
