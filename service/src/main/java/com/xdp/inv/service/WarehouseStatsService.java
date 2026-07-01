/*
package com.xdp.inv.service;

import com.xdp.inv.dto.response.*;
import com.xdp.inv.model.WarehouseMetrics;
import com.xdp.inv.model.WarehouseStats;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.WarehouseMetricsRepo;
import com.xdp.inv.repository.WarehouseStatsRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

*/
/**
 * Service for warehouse statistics based on InvHeader and InvTransaction
 * Provides comprehensive warehouse analytics and reporting
 *//*

@Service
@RequiredArgsConstructor
@Slf4j
public class WarehouseStatsService {

    private final InvTransactionRepo invTransactionRepo;
    private final WarehouseMetricsRepo warehouseMetricsRepo;
    private final WarehouseStatsRepo warehouseStatsRepo;
    private final ItemExchangeService itemExchangeService;

    */
/**
     * Generate comprehensive warehouse statistics for a specific warehouse
     *//*

    @Transactional(readOnly = true)
    public WarehouseStatsResponse getWarehouseStatistics(RequestContext context, Long siteId, Long warehouseId,
                                                         String period, Instant fromDate, Instant toDate) {
        log.info("Generating warehouse statistics for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        // Get transaction data for the warehouse
        List<WarehouseTransactionStatsDTO> transactions = getTransactionsForWarehouse(context, siteId, warehouseId, fromDate, toDate);

        // Calculate statistics
        WarehouseSummaryResponse summary = calculateWarehouseSummary(context, transactions, period);
        List<WarehouseTransactionStatsResponse> transactionStats = calculateTransactionStats(transactions);

        return WarehouseStatsResponse.builder()
                .siteId(siteId)
                .warehouseId(warehouseId)
                .period(period)
                .fromDate(fromDate)
                .toDate(toDate)
                .summary(summary)
                .transactionStats(transactionStats)
                .generatedAt(Instant.now())
                .build();
    }

    */
/**
     * Generate warehouse statistics for all warehouses in a site
     *//*

    @Transactional(readOnly = true)
    public List<WarehouseStatsResponse> getSiteWarehouseStatistics(RequestContext context, Long siteId,
                                                                   String period, Instant fromDate, Instant toDate) {
        log.info("Generating site warehouse statistics for siteId: {}, period: {}", siteId, period);

        // Get all warehouses for the site (this would need to be implemented based on your warehouse structure)
        Set<Long> warehouseIds = getWarehouseIdsForSite(context, siteId);

        return warehouseIds.stream()
                .map(warehouseId -> getWarehouseStatistics(context, siteId, warehouseId, period, fromDate, toDate))
                .collect(Collectors.toList());
    }

    */
/**
     * Generate period-based warehouse metrics
     *//*

    @Transactional
    public void generatePeriodMetrics(RequestContext context, Long siteId, Long warehouseId, String period) {
        log.info("Generating period metrics for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        // Get transactions for the specific period using the new query
        Stream<WarehouseTransactionStatsDTO> transactions = invTransactionRepo.getWarehouseTransactionStatsByPeriod(
                context.getCompanyId(), siteId, warehouseId, period);

        // Group by item and transaction type
        Map<Long, Map<String, List<WarehouseTransactionStatsDTO>>> groupedTransactions = transactions.collect(Collectors.groupingBy(
                WarehouseTransactionStatsDTO::getItemId,
                Collectors.groupingBy(this::getTransactionType)
        ));

        // Generate metrics for each item
        List<WarehouseMetrics> metrics = new ArrayList<>();
        groupedTransactions.forEach((itemId, typeGroups) -> {
            typeGroups.forEach((type, itemTransactions) -> {
                WarehouseMetrics metric = createWarehouseMetric(context, siteId, warehouseId,
                        itemId, period, type, itemTransactions);
                if (metric != null) {
                    metrics.add(metric);
                }
            });
        });

        // Save metrics
        warehouseMetricsRepo.saveAll(metrics);
        log.info("Generated {} period metrics for warehouse: {}", metrics.size(), warehouseId);
    }

    */
/**
     * Generate cumulative warehouse statistics for a period
     * This method calculates cumulative values from the beginning of the period to the current date
     *//*

    @Transactional
    public void generateCumulativeWarehouseStats(RequestContext context, Long siteId, Long warehouseId, String period) {
        log.info("Generating cumulative warehouse statistics for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        // Get all periods from the beginning of the current period to now
        List<String> periodsToProcess = getPeriodsFromStartToCurrent(period);

        // Get all existing metrics for these periods
        List<WarehouseMetrics> existingMetrics = warehouseMetricsRepo.findCumulativeMetricsByPeriods(
                context.getCompanyId(), siteId, warehouseId, periodsToProcess, "PTD");

        // Group by item and type for cumulative calculation
        Map<String, List<WarehouseMetrics>> metricsByItemAndType = existingMetrics.stream()
                .collect(Collectors.groupingBy(metric -> metric.getItemCode() + "_" + metric.getType()));

        // Calculate cumulative values
        List<WarehouseMetrics> cumulativeMetrics = new ArrayList<>();
        metricsByItemAndType.forEach((key, metrics) -> {
            if (!metrics.isEmpty()) {
                WarehouseMetrics firstMetric = metrics.get(0);
                WarehouseMetrics cumulativeMetric = calculateCumulativeMetric(context, firstMetric, metrics, period);
                if (cumulativeMetric != null) {
                    cumulativeMetrics.add(cumulativeMetric);
                }
            }
        });

        // Save cumulative metrics
        if (!cumulativeMetrics.isEmpty()) {
            warehouseMetricsRepo.saveAll(cumulativeMetrics);
            log.info("Generated {} cumulative metrics for warehouse: {}", cumulativeMetrics.size(), warehouseId);
        }
    }

    */
/**
     * Generate comprehensive warehouse statistics and save to WarehouseStats
     * This method aggregates all metrics and creates summary statistics
     *//*

    @Transactional
    public void generateWarehouseStats(RequestContext context, Long siteId, Long warehouseId, String period) {
        log.info("Generating comprehensive warehouse statistics for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        // Get all metrics for the period
        List<WarehouseMetrics> allMetrics = warehouseMetricsRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndPeriod(
                context.getCompanyId(), siteId, warehouseId, period);

        if (allMetrics.isEmpty()) {
            log.warn("No metrics found for warehouse {} in period {}", warehouseId, period);
            return;
        }
        // Group by item for comprehensive statistics
        Map<Long, List<WarehouseMetrics>> metricsByItem = allMetrics.stream()
                .collect(Collectors.groupingBy(WarehouseMetrics::getItemId));
        List<WarehouseStats> warehouseStats = new ArrayList<>();
        // Generate comprehensive stats for each item
        metricsByItem.forEach((itemId, itemMetrics) -> {
            WarehouseStats stats = calculateComprehensiveWarehouseStats(context, siteId, warehouseId,
                    itemId, period, itemMetrics);
            if (stats != null) {
                warehouseStats.add(stats);
            }
        });

        // Save comprehensive warehouse statistics
        if (!warehouseStats.isEmpty()) {
            warehouseStatsRepo.saveAll(warehouseStats);
            log.info("Generated {} comprehensive warehouse statistics for warehouse: {}",
                    warehouseStats.size(), warehouseId);
        }
    }

    */
/**
     * Calculate comprehensive warehouse statistics for a specific item
     *//*

    private WarehouseStats calculateComprehensiveWarehouseStats(RequestContext context, Long siteId, Long warehouseId,
                                                                Long itemId, String period, List<WarehouseMetrics> itemMetrics) {
        if (itemMetrics.isEmpty()) {
            return null;
        }

        // Get item response for unit conversion
        Optional<ItemDTO> itemResponseOpt = itemExchangeService.getItemWithExchanges(context, itemId);
        if (itemResponseOpt.isEmpty()) {
            log.warn("Could not get item information for item: {} in comprehensive stats", itemId);
            return null;
        }

        ItemDTO itemResponse = itemResponseOpt.get();

        // Initialize totals
        double totalInQuantity = 0.0;
        double totalOutQuantity = 0.0;
        double totalInCost = 0.0;
        double totalOutCost = 0.0;
        long totalInTransactions = 0L;
        long totalOutTransactions = 0L;
        String lastTransactionDate = null;

        // Process each metric
        for (WarehouseMetrics metric : itemMetrics) {
            String type = metric.getType();
            Double quantity = metric.getQuantity() != null ? metric.getQuantity() : 0.0;
            Double cost = metric.getCost() != null ? metric.getCost() : 0.0;
            Long transactionCount = metric.getTransactionCount() != null ? metric.getTransactionCount() : 0L;

            // Categorize by transaction type
            if (isInboundTransaction(type)) {
                totalInQuantity += quantity;
                totalInCost += cost;
                totalInTransactions += transactionCount;
            } else if (isOutboundTransaction(type)) {
                totalOutQuantity += quantity;
                totalOutCost += cost;
                totalOutTransactions += transactionCount;
            }
        }

        // Calculate beginning values from previous period's ending values
        double beginningQuantity = 0.0;
        double beginningCost = 0.0;
        try {
            String previousPeriod = getPreviousPeriod(period);
            if (previousPeriod != null && !previousPeriod.isEmpty()) {
                var prevStatsOpt = warehouseStatsRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndPeriod(
                        context.getCompanyId(), siteId, warehouseId, itemId, previousPeriod);
                if (prevStatsOpt.isPresent()) {
                    WarehouseStats prev = prevStatsOpt.get();
                    beginningQuantity = prev.getEndingQuantity() != null ? prev.getEndingQuantity() : 0.0;
                    beginningCost = prev.getEndingCost() != null ? prev.getEndingCost() : 0.0;
                } else {
                    log.info("No previous stats found for {}/{}/{}/{} period {} -> beginning defaults to zero",
                            siteId, warehouseId, itemId, context.getCompanyId(), previousPeriod);
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to derive beginning balances for period {} item {}: {}", period, itemId, ex.getMessage());
        }
        double endingQuantity = beginningQuantity + totalInQuantity - totalOutQuantity;
        double endingCost = beginningCost + totalInCost - totalOutCost;

        // Calculate additional metrics
        double averageCost = (totalInQuantity + totalOutQuantity) > 0 ?
                (totalInCost + totalOutCost) / (totalInQuantity + totalOutQuantity) : 0.0;

        double turnoverRate = totalOutQuantity > 0 && endingQuantity > 0 ?
                totalOutQuantity / endingQuantity : 0.0;

        return WarehouseStats.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(1)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .itemId(itemId)
                .period(period)
                .beginningCost(beginningCost)
                .beginningQuantity(beginningQuantity)
                .endingCost(endingCost)
                .endingQuantity(endingQuantity)
                .totalInQuantity(totalInQuantity)
                .totalOutQuantity(totalOutQuantity)
                .totalInCost(totalInCost)
                .totalOutCost(totalOutCost)
                .totalInTransactions(totalInTransactions)
                .totalOutTransactions(totalOutTransactions)
                .averageCost(averageCost)
                .turnoverRate(turnoverRate)
                .lastTransactionDate(lastTransactionDate)
                .build();
    }

    */
/**
     * Compute previous period key for format YYYYMM. Handles year boundary.
     *//*

    private String getPreviousPeriod(String currentPeriod) {
        if (currentPeriod == null || currentPeriod.length() != 6) {
            return null;
        }
        try {
            int year = Integer.parseInt(currentPeriod.substring(0, 4));
            int month = Integer.parseInt(currentPeriod.substring(4, 6));
            month -= 1;
            if (month == 0) {
                month = 12;
                year -= 1;
            }
            return String.format("%04d%02d", year, month);
        } catch (Exception e) {
            log.warn("Invalid period format for previous period computation: {}", currentPeriod);
            return null;
        }
    }

    */
/**
     * Check if transaction type is inbound
     *//*

    private boolean isInboundTransaction(String type) {
        return "GR".equals(type) || "TI".equals(type) || "ADJ".equals(type);
    }

    */
/**
     * Check if transaction type is outbound
     *//*

    private boolean isOutboundTransaction(String type) {
        return "GI".equals(type) || "TO".equals(type);
    }

    */
/**
     * Get comprehensive warehouse statistics from WarehouseStats
     *//*

    @Transactional(readOnly = true)
    public List<WarehouseStats> getComprehensiveWarehouseStats(RequestContext context, Long siteId, Long warehouseId, String period) {
        log.info("Getting comprehensive warehouse statistics for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        return warehouseStatsRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndPeriod(
                context.getCompanyId(), siteId, warehouseId, period);
    }

    */
/**
     * Get aggregated warehouse statistics from WarehouseStats
     *//*

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAggregatedWarehouseStatsFromStats(RequestContext context, Long siteId, Long warehouseId, String period) {
        log.info("Getting aggregated warehouse statistics from WarehouseStats for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        List<Object[]> results = warehouseStatsRepo.getAggregatedStatsByWarehouse(
                context.getCompanyId(), siteId, warehouseId, period);

        return results.stream()
                .map(this::convertToAggregatedStatsMap)
                .collect(Collectors.toList());
    }

    */
/**
     * Get comprehensive statistics for all warehouses in a site
     *//*

    @Transactional(readOnly = true)
    public List<WarehouseStats> getSiteComprehensiveWarehouseStats(RequestContext context, Long siteId, String period) {
        log.info("Getting site comprehensive warehouse statistics for siteId: {}, period: {}", siteId, period);

        return warehouseStatsRepo.findByCompanyIdAndSiteIdAndPeriod(
                context.getCompanyId(), siteId, period);
    }

    */
/**
     * Get comprehensive statistics with cumulative data
     *//*

    @Transactional(readOnly = true)
    public Map<String, Object> getComprehensiveStatsWithCumulative(RequestContext context, Long siteId, Long warehouseId, String period) {
        log.info("Getting comprehensive stats with cumulative data for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        // Get current period stats
        List<WarehouseStats> currentStats = getComprehensiveWarehouseStats(context, siteId, warehouseId, period);

        // Get cumulative stats (YTD)
        List<String> periodsToProcess = getPeriodsFromStartToCurrent(period);
        List<WarehouseStats> cumulativeStats = warehouseStatsRepo.findStatsByPeriods(
                context.getCompanyId(), siteId, warehouseId, periodsToProcess);

        // Calculate totals
        Map<String, Object> result = new HashMap<>();
        result.put("period", period);
        result.put("currentStats", currentStats);
        result.put("cumulativeStats", cumulativeStats);

        // Calculate summary
        Map<String, Object> currentSummary = calculateStatsSummary(currentStats);
        Map<String, Object> cumulativeSummary = calculateStatsSummary(cumulativeStats);

        result.put("currentSummary", currentSummary);
        result.put("cumulativeSummary", cumulativeSummary);
        result.put("generatedAt", Instant.now());

        return result;
    }

    */
/**
     * Convert aggregated stats result to Map
     *//*

    private Map<String, Object> convertToAggregatedStatsMap(Object[] result) {
        Map<String, Object> statsMap = new HashMap<>();
        statsMap.put("warehouseId", result[0]);
        statsMap.put("siteId", result[1]);
        statsMap.put("totalInQuantity", result[2]);
        statsMap.put("totalOutQuantity", result[3]);
        statsMap.put("totalInCost", result[4]);
        statsMap.put("totalOutCost", result[5]);
        statsMap.put("totalInTransactions", result[6]);
        statsMap.put("totalOutTransactions", result[7]);
        statsMap.put("averageCost", result[8]);
        statsMap.put("turnoverRate", result[9]);
        return statsMap;
    }

    */
/**
     * Calculate summary from WarehouseStats list
     *//*

    private Map<String, Object> calculateStatsSummary(List<WarehouseStats> stats) {
        if (stats.isEmpty()) {
            Map<String, Object> emptySummary = new HashMap<>();
            emptySummary.put("totalInQuantity", 0.0);
            emptySummary.put("totalOutQuantity", 0.0);
            emptySummary.put("totalInCost", 0.0);
            emptySummary.put("totalOutCost", 0.0);
            emptySummary.put("totalInTransactions", 0L);
            emptySummary.put("totalOutTransactions", 0L);
            emptySummary.put("averageCost", 0.0);
            emptySummary.put("turnoverRate", 0.0);
            return emptySummary;
        }

        double totalInQuantity = stats.stream()
                .mapToDouble(s -> s.getTotalInQuantity() != null ? s.getTotalInQuantity() : 0.0)
                .sum();

        double totalOutQuantity = stats.stream()
                .mapToDouble(s -> s.getTotalOutQuantity() != null ? s.getTotalOutQuantity() : 0.0)
                .sum();

        double totalInCost = stats.stream()
                .mapToDouble(s -> s.getTotalInCost() != null ? s.getTotalInCost() : 0.0)
                .sum();

        double totalOutCost = stats.stream()
                .mapToDouble(s -> s.getTotalOutCost() != null ? s.getTotalOutCost() : 0.0)
                .sum();

        long totalInTransactions = stats.stream()
                .mapToLong(s -> s.getTotalInTransactions() != null ? s.getTotalInTransactions() : 0L)
                .sum();

        long totalOutTransactions = stats.stream()
                .mapToLong(s -> s.getTotalOutTransactions() != null ? s.getTotalOutTransactions() : 0L)
                .sum();

        double averageCost = stats.stream()
                .mapToDouble(s -> s.getAverageCost() != null ? s.getAverageCost() : 0.0)
                .average()
                .orElse(0.0);

        double turnoverRate = stats.stream()
                .mapToDouble(s -> s.getTurnoverRate() != null ? s.getTurnoverRate() : 0.0)
                .average()
                .orElse(0.0);

        Map<String, Object> summary = new HashMap<>();
        summary.put("totalInQuantity", totalInQuantity);
        summary.put("totalOutQuantity", totalOutQuantity);
        summary.put("totalInCost", totalInCost);
        summary.put("totalOutCost", totalOutCost);
        summary.put("totalInTransactions", totalInTransactions);
        summary.put("totalOutTransactions", totalOutTransactions);
        summary.put("averageCost", averageCost);
        summary.put("turnoverRate", turnoverRate);
        summary.put("itemCount", stats.size());

        return summary;
    }

    */
/**
     * Get warehouse statistics with cumulative data
     *//*

    @Transactional(readOnly = true)
    public WarehouseStatsResponse getWarehouseStatisticsWithCumulative(RequestContext context, Long siteId, Long warehouseId,
                                                                       String period, Instant fromDate, Instant toDate) {
        log.info("Getting warehouse statistics with cumulative data for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        // Get regular statistics
        WarehouseStatsResponse regularStats = getWarehouseStatistics(context, siteId, warehouseId, period, fromDate, toDate);

        // Get cumulative metrics for the period
        List<WarehouseMetrics> cumulativeMetrics = warehouseMetricsRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndPeriodAndScope(
                context.getCompanyId(), siteId, warehouseId, period, "YTD");

        // Calculate cumulative summary
        WarehouseSummaryResponse cumulativeSummary = calculateCumulativeSummary(cumulativeMetrics, period);

        // Convert cumulative metrics to response DTOs
        List<WarehouseMetricsResponse> cumulativeMetricsResponse = cumulativeMetrics.stream()
                .map(this::convertToMetricsResponse)
                .collect(Collectors.toList());

        // Add cumulative data to response
        return WarehouseStatsResponse.builder()
                .siteId(siteId)
                .warehouseId(warehouseId)
                .period(period)
                .fromDate(fromDate)
                .toDate(toDate)
                .summary(regularStats.getSummary())
                .transactionStats(regularStats.getTransactionStats())
                .cumulativeSummary(cumulativeSummary)
                .cumulativeMetrics(cumulativeMetricsResponse)
                .generatedAt(Instant.now())
                .build();
    }

    */
/**
     * Get warehouse statistics with pagination
     *//*

    @Transactional(readOnly = true)
    public Page<WarehouseStatsResponse> getWarehouseStatisticsPage(RequestContext context, Long siteId,
                                                                   Long warehouseId, String period,
                                                                   Instant fromDate, Instant toDate, Pageable pageable) {
        log.info("Getting paginated warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);

        // This would need to be implemented based on your specific pagination requirements
        // For now, returning a simple implementation
        List<WarehouseStatsResponse> allStats = List.of(
                getWarehouseStatistics(context, siteId, warehouseId, period, fromDate, toDate)
        );

        return new PageImpl<>(allStats, pageable, allStats.size());
    }

    */
/**
     * Get transaction statistics for a specific warehouse
     *//*

    @Transactional(readOnly = true)
    public List<WarehouseTransactionStatsResponse> getTransactionStatistics(RequestContext context,
                                                                            Long siteId, Long warehouseId,
                                                                            String transactionType,
                                                                            Instant fromDate, Instant toDate) {
        log.info("Getting transaction statistics for warehouse: {}, type: {}", warehouseId, transactionType);

        List<WarehouseTransactionStatsDTO> transactions = getTransactionsForWarehouse(context, siteId, warehouseId, fromDate, toDate);

        if (transactionType != null && !transactionType.isEmpty()) {
            transactions = transactions.stream()
                    .filter(t -> getTransactionType(t).equals(transactionType))
                    .collect(Collectors.toList());
        }

        return calculateTransactionStats(transactions);
    }

    */
/**
     * Get aggregated warehouse statistics by period using optimized query
     *//*

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAggregatedWarehouseStats(RequestContext context,
                                                                 Long siteId, Long warehouseId,
                                                                 String period) {
        log.info("Getting aggregated warehouse statistics for siteId: {}, warehouseId: {}, period: {}",
                siteId, warehouseId, period);

        List<Object[]> results = invTransactionRepo.getAggregatedWarehouseStatsByPeriod(
                context.getCompanyId(), siteId, warehouseId, period);

        return results.stream()
                .map(row -> {
                    Map<String, Object> stats = new HashMap<>();
                    stats.put("period", row[0]);
                    stats.put("warehouseId", row[1]);
                    stats.put("siteId", row[2]);
                    stats.put("itemId", row[3]);
                    stats.put("transactionType", row[4]);
                    stats.put("transCode", row[5]);
                    stats.put("type", row[6]);
                    stats.put("totalInQuantity", row[7]);
                    stats.put("totalOutQuantity", row[8]);
                    stats.put("totalInAmount", row[9]);
                    stats.put("totalOutAmount", row[10]);
                    stats.put("transactionCount", row[11]);
                    return stats;
                })
                .collect(Collectors.toList());
    }

    // =============== Private Helper Methods ===============

    private List<WarehouseTransactionStatsDTO> getTransactionsForWarehouse(RequestContext context, Long siteId,
                                                                           Long warehouseId, Instant fromDate, Instant toDate) {
        return invTransactionRepo.getWarehouseTransactionStats(
                context.getCompanyId(), siteId, warehouseId, fromDate, toDate);
    }

    */
/**
     * Get list of periods from start of current period to current date
     *//*

    private List<String> getPeriodsFromStartToCurrent(String currentPeriod) {
        List<String> periods = new ArrayList<>();
        LocalDate now = LocalDate.now();

        try {
            // Parse current period (format: YYYY-MM for month, YYYY for year, etc.)
            if (currentPeriod.matches("\\d{4}-\\d{2}")) {
                // Monthly periods
                LocalDate startDate = LocalDate.parse(currentPeriod + "01");
                LocalDate current = startDate;

                while (!current.isAfter(now) && current.getYear() == startDate.getYear()) {
                    periods.add(current.format(DateTimeFormatter.ofPattern("yyyyMM")));
                    current = current.plusMonths(1);
                }
            } else if (currentPeriod.matches("\\d{4}")) {
                // Yearly periods
                int year = Integer.parseInt(currentPeriod);
                LocalDate startDate = LocalDate.of(year, 1, 1);
                LocalDate current = startDate;

                while (!current.isAfter(now) && current.getYear() == year) {
                    periods.add(current.format(DateTimeFormatter.ofPattern("yyyyMM")));
                    current = current.plusMonths(1);
                }
            } else {
                // Default to current month
                periods.add(now.format(DateTimeFormatter.ofPattern("yyyyMM")));
            }
        } catch (Exception e) {
            log.error("Error parsing period {}: {}", currentPeriod, e.getMessage());
            periods.add(now.format(DateTimeFormatter.ofPattern("yyyyMM")));
        }

        return periods;
    }

    */
/**
     * Calculate cumulative metric from multiple period metrics
     *//*

    private WarehouseMetrics calculateCumulativeMetric(RequestContext context, WarehouseMetrics firstMetric,
                                                       List<WarehouseMetrics> metrics, String period) {
        if (metrics.isEmpty()) {
            return null;
        }

        // Sort metrics by period to ensure correct cumulative calculation
        metrics.sort((m1, m2) -> m1.getPeriod().compareTo(m2.getPeriod()));

        // Calculate cumulative values
        double cumulativeQuantity = 0.0;
        double cumulativeCost = 0.0;
        long cumulativeTransactionCount = 0;
        double totalCost = 0.0;
        double totalQuantity = 0.0;

        for (WarehouseMetrics metric : metrics) {
            cumulativeQuantity += metric.getQuantity() != null ? metric.getQuantity() : 0.0;
            cumulativeCost += metric.getCost() != null ? metric.getCost() : 0.0;
            cumulativeTransactionCount += metric.getTransactionCount() != null ? metric.getTransactionCount() : 0;
            totalCost += metric.getCost() != null ? metric.getCost() : 0.0;
            totalQuantity += metric.getQuantity() != null ? metric.getQuantity() : 0.0;
        }

        // Calculate average unit cost
        double averageUnitCost = totalQuantity > 0 ? totalCost / totalQuantity : 0.0;

        return WarehouseMetrics.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(1)
                .siteId(firstMetric.getSiteCode())
                .warehouseId(firstMetric.getWarehouseCode())
                .itemId(firstMetric.getItemCode())
                .period(period)
                .type(firstMetric.getType())
                .scope("YTD") // Year-to-Instant cumulative
                .quantity(cumulativeQuantity)
                .cost(cumulativeCost)
                .transactionCount(cumulativeTransactionCount)
                .unit(firstMetric.getUnit())
                .description("Cumulative statistics from " + metrics.get(0).getPeriod() + " to " + period +
                        " (Avg Unit Cost: " + String.format("%.2f", averageUnitCost) + ")")
                .build();
    }

    */
/**
     * Calculate cumulative summary from cumulative metrics
     *//*

    private WarehouseSummaryResponse calculateCumulativeSummary(List<WarehouseMetrics> cumulativeMetrics, String period) {
        if (cumulativeMetrics.isEmpty()) {
            return WarehouseSummaryResponse.builder()
                    .totalQuantity(0.0)
                    .totalAmount(BigDecimal.ZERO)
                    .totalTransactions(0L)
                    .transactionTypeCounts(new HashMap<>())
                    .period(period)
                    .build();
        }

        // Calculate totals
        double totalQuantity = cumulativeMetrics.stream()
                .mapToDouble(m -> m.getQuantity() != null ? m.getQuantity() : 0.0)
                .sum();

        BigDecimal totalAmount = cumulativeMetrics.stream()
                .map(m -> BigDecimal.valueOf(m.getCost() != null ? m.getCost() : 0.0))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long totalTransactions = cumulativeMetrics.stream()
                .mapToLong(m -> m.getTransactionCount() != null ? m.getTransactionCount() : 0L)
                .sum();

        // Group by transaction type
        Map<String, Long> transactionTypeCounts = cumulativeMetrics.stream()
                .collect(Collectors.groupingBy(
                        WarehouseMetrics::getType,
                        Collectors.summingLong(m -> m.getTransactionCount() != null ? m.getTransactionCount() : 0L)
                ));

        return WarehouseSummaryResponse.builder()
                .totalQuantity(totalQuantity)
                .totalAmount(totalAmount)
                .totalTransactions(totalTransactions)
                .transactionTypeCounts(transactionTypeCounts)
                .period(period)
                .build();
    }

    */
/**
     * Convert WarehouseMetrics to WarehouseMetricsResponse
     *//*

    private WarehouseMetricsResponse convertToMetricsResponse(WarehouseMetrics metrics) {
        return WarehouseMetricsResponse.builder()
                .id(metrics.getId())
                .siteId(metrics.getSiteCode())
                .warehouseId(metrics.getWarehouseCode())
                .itemId(metrics.getItemCode())
                .period(metrics.getPeriod())
                .type(metrics.getType())
                .scope(metrics.getScope())
                .quantity(metrics.getQuantity())
                .cost(metrics.getCost())
                .transactionCount(metrics.getTransactionCount())
                .unit(metrics.getUnit())
                .description(metrics.getDescription())
                .createDate(metrics.getCreateDate())
                .modifiedDate(metrics.getModifiedDate())
                .status(metrics.getStatus())
                .companyId(metrics.getCompanyId())
                .createBy(metrics.getCreateBy())
                .updateBy(metrics.getUpdateBy())
                .build();
    }

    private Set<Long> getWarehouseIdsForSite(RequestContext context, Long siteId) {
        // This would need to be implemented based on your warehouse structure
        // For now, returning a placeholder
        return Set.of(1L, 2L, 3L); // Placeholder
    }

    private WarehouseSummaryResponse calculateWarehouseSummary(RequestContext context, List<WarehouseTransactionStatsDTO> transactions, String period) {
        // Group transactions by item to convert quantities to base units
        Map<Long, List<WarehouseTransactionStatsDTO>> transactionsByItem = transactions.stream()
                .collect(Collectors.groupingBy(WarehouseTransactionStatsDTO::getItemId));

        double totalQuantityInBaseUnits = 0.0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        long totalTransactions = transactions.size();

        // Convert quantities to base units for each item
        for (Map.Entry<Long, List<WarehouseTransactionStatsDTO>> entry : transactionsByItem.entrySet()) {
            Long itemId = entry.getKey();
            List<WarehouseTransactionStatsDTO> itemTransactions = entry.getValue();

            // Get item response once for this item to avoid multiple cache calls
            Optional<ItemDTO> itemResponseOpt = itemExchangeService.getItemWithExchanges(context, itemId);
            if (itemResponseOpt.isEmpty()) {
                log.warn("Could not get item information for item: {} in summary calculation", itemId);
                // Use original quantities for this item
                for (WarehouseTransactionStatsDTO transaction : itemTransactions) {
                    totalQuantityInBaseUnits += transaction.getQuantity() != null ? transaction.getQuantity() : 0.0;
                    totalAmount = totalAmount.add(transaction.getTotalAmount() != null ? transaction.getTotalAmount() : BigDecimal.ZERO);
                }
                continue;
            }

            ItemDTO itemResponse = itemResponseOpt.get();
            String baseUnit = itemResponse.getUnit();

            for (WarehouseTransactionStatsDTO transaction : itemTransactions) {
                try {
                    Double quantity = transaction.getQuantity();
                    if (quantity == null || quantity == 0) {
                        continue;
                    }

                    String transactionUnit = transaction.getUnit();
                    Double convertedQuantity = quantity;

                    // Convert to base unit if different and base unit is available - using optimized version
                    if (baseUnit != null && !Objects.equals(transactionUnit, baseUnit)) {
                        convertedQuantity = itemExchangeService.convertQuantity(
                                context, itemId, transactionUnit, quantity, itemResponse);

                        if (convertedQuantity == null || convertedQuantity <= 0) {
                            log.warn("Failed to convert quantity {} {} to base unit {} for item {} in summary. Using original quantity.",
                                    quantity, transactionUnit, baseUnit, itemId);
                            convertedQuantity = quantity;
                        }
                    }

                    totalQuantityInBaseUnits += convertedQuantity;
                    totalAmount = totalAmount.add(transaction.getTotalAmount() != null ? transaction.getTotalAmount() : BigDecimal.ZERO);

                } catch (Exception e) {
                    log.error("Error processing transaction {} for summary: {}", transaction.getId(), e.getMessage());
                }
            }
        }

        Map<String, Long> transactionTypeCounts = transactions.stream()
                .collect(Collectors.groupingBy(
                        this::getTransactionType,
                        Collectors.counting()
                ));

        return WarehouseSummaryResponse.builder()
                .totalQuantity(totalQuantityInBaseUnits)
                .totalAmount(totalAmount)
                .totalTransactions(totalTransactions)
                .transactionTypeCounts(transactionTypeCounts)
                .period(period)
                .build();
    }

    private List<WarehouseTransactionStatsResponse> calculateTransactionStats(List<WarehouseTransactionStatsDTO> transactions) {
        return transactions.stream()
                .collect(Collectors.groupingBy(
                        t -> t.getItemCode() + "_" + getTransactionType(t),
                        Collectors.toList()
                ))
                .entrySet()
                .stream()
                .map(entry -> {
                    List<WarehouseTransactionStatsDTO> itemTransactions = entry.getValue();
                    WarehouseTransactionStatsDTO first = itemTransactions.get(0);

                    double totalQuantity = itemTransactions.stream()
                            .mapToDouble(t -> t.getQuantity() != null ? t.getQuantity() : 0.0)
                            .sum();

                    BigDecimal totalAmount = itemTransactions.stream()
                            .map(t -> t.getTotalAmount() != null ? t.getTotalAmount() : BigDecimal.ZERO)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);

                    return WarehouseTransactionStatsResponse.builder()
                            .itemId(first.getItemCode())
                            .itemCode(first.getItemCode())
                            .transactionType(getTransactionType(first))
                            .totalQuantity(totalQuantity)
                            .totalAmount(totalAmount)
                            .transactionCount((long) itemTransactions.size())
                            .build();
                })
                .collect(Collectors.toList());
    }

    private String getTransactionType(WarehouseTransactionStatsDTO transaction) {
        // Use the transaction type from InvHeader
        if (transaction.getTransaction() != null) {
            return transaction.getTransaction();
        }
        // Fallback to quantity sign if transaction type is not available
        return transaction.getQuantity() != null && transaction.getQuantity() > 0 ? "IN" : "OUT";
    }

    private LocalDate[] getPeriodDateRange(String period) {
        LocalDate now = LocalDate.now();
        LocalDate start, end;

        switch (period.toUpperCase()) {
            case "MONTH":
                start = now.withDayOfMonth(1);
                end = now.withDayOfMonth(now.lengthOfMonth());
                break;
            case "QUARTER":
                int quarter = (now.getMonthValue() - 1) / 3 + 1;
                start = now.withMonth((quarter - 1) * 3 + 1).withDayOfMonth(1);
                end = start.plusMonths(2).withDayOfMonth(start.plusMonths(2).lengthOfMonth());
                break;
            case "YEAR":
                start = now.withDayOfYear(1);
                end = now.withDayOfYear(now.lengthOfYear());
                break;
            default:
                start = now.minusDays(30);
                end = now;
        }

        return new LocalDate[]{start, end};
    }

    private WarehouseMetrics createWarehouseMetric(RequestContext context, Long siteId, Long warehouseId,
                                                   Long itemId, String period, String type,
                                                   List<WarehouseTransactionStatsDTO> transactions) {
        if (transactions.isEmpty()) {
            return null;
        }
        // Get item response once to avoid multiple cache calls
        Optional<ItemDTO> itemResponseOpt = itemExchangeService.getItemWithExchanges(context, itemId);
        if (itemResponseOpt.isEmpty()) {
            log.warn("Could not get item information for item: {}", itemId);
            return null;
        }
        ItemDTO itemResponse = itemResponseOpt.get();
        String baseUnit = itemResponse.getUnit();
        if (baseUnit == null || baseUnit.isEmpty()) {
            log.warn("Base unit not found for item: {}", itemId);
            baseUnit = transactions.get(0).getUnit(); // Fallback to first transaction unit
        }
        // Convert all quantities to base unit and calculate totals
        double totalQuantityInBaseUnit = 0.0;
        double totalCost = 0.0;
        int validTransactions = 0;

        for (WarehouseTransactionStatsDTO transaction : transactions) {
            try {
                Double quantity = transaction.getQuantity();
                if (quantity == null || quantity == 0) {
                    continue;
                }
                String transactionUnit = transaction.getUnit();
                Double convertedQuantity = quantity;
                convertedQuantity = itemExchangeService.convertQuantity(context, itemId, transactionUnit, quantity, itemResponse);
                if (convertedQuantity == null || convertedQuantity <= 0) {
                    convertedQuantity = quantity;
                }
                totalQuantityInBaseUnit += convertedQuantity;
                totalCost += transaction.getTotalAmount() != null ? transaction.getTotalAmount().doubleValue() : 0.0;
                validTransactions++;

            } catch (Exception e) {
                log.error("Error processing transaction {} for item {}: {}", transaction.getId(), itemId, e.getMessage());
            }
        }
        if (validTransactions == 0) {
            log.warn("No valid transactions found for item {} in period {}", itemId, period);
            return null;
        }
        return WarehouseMetrics.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(1)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .itemId(itemId)
                .period(period)
                .type(type)
                .scope("PTD") // Period-to-Instant
                .quantity(totalQuantityInBaseUnit)
                .cost(totalCost)
                .transactionCount((long) validTransactions)
                .unit(baseUnit)
                .build();
    }

}
*/
