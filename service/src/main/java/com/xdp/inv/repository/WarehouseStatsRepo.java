/*
package com.xdp.inv.repository;

import com.xdp.inv.model.WarehouseStats;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WarehouseStatsRepo extends BaseRepo<WarehouseStats, Long> {
    
    Optional<WarehouseStats> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndPeriod(
            Long companyId, Long siteId, Long warehouseId, Long itemId, String period);
    
    List<WarehouseStats> findByCompanyIdAndSiteIdAndWarehouseIdAndPeriod(
            Long companyId, Long siteId, Long warehouseId, String period);
    
    List<WarehouseStats> findByCompanyIdAndSiteIdAndPeriod(
            Long companyId, Long siteId, String period);
    
    @Query("SELECT ws FROM WarehouseStats ws " +
           "WHERE ws.companyId = :companyId " +
           "AND ws.siteId = :siteId " +
           "AND ws.warehouseId = :warehouseId " +
           "AND ws.period = :period " +
           "ORDER BY ws.itemId")
    List<WarehouseStats> findStatsByWarehouseAndPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);
    
    @Query("SELECT ws FROM WarehouseStats ws " +
           "WHERE ws.companyId = :companyId " +
           "AND ws.siteId = :siteId " +
           "AND ws.period = :period " +
           "ORDER BY ws.warehouseId, ws.itemId")
    List<WarehouseStats> findStatsBySiteAndPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("period") String period);
    
    @Query("SELECT " +
           "ws.warehouseId as warehouseId, " +
           "ws.siteId as siteId, " +
           "SUM(ws.totalInQuantity) as totalInQuantity, " +
           "SUM(ws.totalOutQuantity) as totalOutQuantity, " +
           "SUM(ws.totalInCost) as totalInCost, " +
           "SUM(ws.totalOutCost) as totalOutCost, " +
           "SUM(ws.totalInTransactions) as totalInTransactions, " +
           "SUM(ws.totalOutTransactions) as totalOutTransactions, " +
           "AVG(ws.averageCost) as averageCost, " +
           "AVG(ws.turnoverRate) as turnoverRate " +
           "FROM WarehouseStats ws " +
           "WHERE ws.companyId = :companyId " +
           "AND ws.siteId = :siteId " +
           "AND ws.warehouseId = :warehouseId " +
           "AND ws.period = :period " +
           "GROUP BY ws.warehouseId, ws.siteId")
    List<Object[]> getAggregatedStatsByWarehouse(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);
    
    @Query("SELECT " +
           "ws.siteId as siteId, " +
           "SUM(ws.totalInQuantity) as totalInQuantity, " +
           "SUM(ws.totalOutQuantity) as totalOutQuantity, " +
           "SUM(ws.totalInCost) as totalInCost, " +
           "SUM(ws.totalOutCost) as totalOutCost, " +
           "SUM(ws.totalInTransactions) as totalInTransactions, " +
           "SUM(ws.totalOutTransactions) as totalOutTransactions, " +
           "AVG(ws.averageCost) as averageCost, " +
           "AVG(ws.turnoverRate) as turnoverRate " +
           "FROM WarehouseStats ws " +
           "WHERE ws.companyId = :companyId " +
           "AND ws.siteId = :siteId " +
           "AND ws.period = :period " +
           "GROUP BY ws.siteId")
    List<Object[]> getAggregatedStatsBySite(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("period") String period);
    
    @Query("SELECT ws FROM WarehouseStats ws " +
           "WHERE ws.companyId = :companyId " +
           "AND ws.siteId = :siteId " +
           "AND ws.warehouseId = :warehouseId " +
           "AND ws.period IN :periods " +
           "ORDER BY ws.period, ws.itemId")
    List<WarehouseStats> findStatsByPeriods(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("periods") List<String> periods);
    
    @Query("SELECT ws FROM WarehouseStats ws " +
           "WHERE ws.companyId = :companyId " +
           "AND ws.siteId = :siteId " +
           "AND ws.warehouseId = :warehouseId " +
           "AND ws.itemId = :itemId " +
           "AND ws.period IN :periods " +
           "ORDER BY ws.period")
    List<WarehouseStats> findStatsByItemAndPeriods(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("itemId") Long itemId,
            @Param("periods") List<String> periods);
}*/
