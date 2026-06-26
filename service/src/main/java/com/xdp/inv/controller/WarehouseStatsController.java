/*
package com.xdp.inv.controller;

import com.xdp.inv.dto.response.WarehouseStatsResponse;
import com.xdp.inv.dto.response.WarehouseTransactionStatsResponse;
import com.xdp.inv.service.WarehouseStatsService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

*/
/**
 * Controller for warehouse statistics based on InvHeader and InvTransaction
 *//*

@RestController
@RequestMapping("/stats")
@RequiredArgsConstructor
@Slf4j
public class WarehouseStatsController {

    private final WarehouseStatsService warehouseStatsService;

    */
/**
     * Get warehouse statistics for a specific warehouse
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}")
    public ResponseEntity<?> getWarehouseStatistics(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant toDate) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
            
            WarehouseStatsResponse response = warehouseStatsService.getWarehouseStatistics(
                    context, siteId, warehouseId, period, fromDate, toDate);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get warehouse statistics for all warehouses in a site
     *//*

    @GetMapping("/site/{siteId}")
    public ResponseEntity<?> getSiteWarehouseStatistics(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant toDate) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting site warehouse statistics for siteId: {}", siteId);
            
            List<WarehouseStatsResponse> response = warehouseStatsService.getSiteWarehouseStatistics(
                    context, siteId, period, fromDate, toDate);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get paginated warehouse statistics
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/page")
    public ResponseEntity<?> getWarehouseStatisticsPage(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant toDate,
            Pageable pageable) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting paginated warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
            
            Page<WarehouseStatsResponse> response = warehouseStatsService.getWarehouseStatisticsPage(
                    context, siteId, warehouseId, period, fromDate, toDate, pageable);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get transaction statistics for a specific warehouse
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/transactions")
    public ResponseEntity<?> getTransactionStatistics(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam(required = false) String transactionType,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant toDate) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting transaction statistics for siteId: {}, warehouseId: {}, type: {}", 
                    siteId, warehouseId, transactionType);
            
            List<WarehouseTransactionStatsResponse> response = warehouseStatsService.getTransactionStatistics(
                    context, siteId, warehouseId, transactionType, fromDate, toDate);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Generate period-based warehouse metrics
     *//*

    @PostMapping("/warehouse/{siteId}/{warehouseId}/generate-metrics")
    public ResponseEntity<?> generatePeriodMetrics(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Generating period metrics for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            warehouseStatsService.generatePeriodMetrics(context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess("Period metrics generated successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get aggregated warehouse statistics by period
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/aggregated")
    public ResponseEntity<?> getAggregatedWarehouseStats(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting aggregated warehouse statistics for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            List<Map<String, Object>> response = warehouseStatsService.getAggregatedWarehouseStats(
                    context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Generate cumulative warehouse statistics for a period
     *//*

    @PostMapping("/warehouse/{siteId}/{warehouseId}/generate-cumulative")
    public ResponseEntity<?> generateCumulativeWarehouseStats(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Generating cumulative warehouse statistics for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            warehouseStatsService.generateCumulativeWarehouseStats(context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess("Cumulative warehouse statistics generated successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get warehouse statistics with cumulative data
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/cumulative")
    public ResponseEntity<?> getWarehouseStatisticsWithCumulative(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Instant toDate) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting warehouse statistics with cumulative data for siteId: {}, warehouseId: {}", 
                    siteId, warehouseId);
            
            WarehouseStatsResponse response = warehouseStatsService.getWarehouseStatisticsWithCumulative(
                    context, siteId, warehouseId, period, fromDate, toDate);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Generate comprehensive warehouse statistics and save to WarehouseStats
     *//*

    @PostMapping("/warehouse/{siteId}/{warehouseId}/generate-comprehensive")
    public ResponseEntity<?> generateComprehensiveWarehouseStats(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Generating comprehensive warehouse statistics for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            warehouseStatsService.generateWarehouseStats(context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess("Comprehensive warehouse statistics generated successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get comprehensive warehouse statistics from WarehouseStats
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/comprehensive")
    public ResponseEntity<?> getComprehensiveWarehouseStats(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting comprehensive warehouse statistics for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            List<com.xdp.inv.model.WarehouseStats> response = warehouseStatsService.getComprehensiveWarehouseStats(
                    context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get aggregated warehouse statistics from WarehouseStats
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/comprehensive-aggregated")
    public ResponseEntity<?> getComprehensiveAggregatedWarehouseStats(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting comprehensive aggregated warehouse statistics for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            List<Map<String, Object>> response = warehouseStatsService.getAggregatedWarehouseStatsFromStats(
                    context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Get comprehensive statistics with cumulative data from WarehouseStats
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}/comprehensive-cumulative")
    public ResponseEntity<?> getComprehensiveStatsWithCumulative(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId,
            @RequestParam String period) {
        
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            log.info("Getting comprehensive stats with cumulative data for siteId: {}, warehouseId: {}, period: {}", 
                    siteId, warehouseId, period);
            
            Map<String, Object> response = warehouseStatsService.getComprehensiveStatsWithCumulative(
                    context, siteId, warehouseId, period);
            
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
*/
