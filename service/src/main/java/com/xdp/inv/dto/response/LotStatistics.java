package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

/**
 * DTO cho thống kê tổng quan về lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotStatistics {
    
    /**
     * Tổng số lot
     */
    private Long totalLots;
    
    /**
     * Tổng số lot đang hoạt động
     */
    private Long activeLots;
    
    /**
     * Tổng số lot đã đóng
     */
    private Long closedLots;
    
    /**
     * Tổng số lot sắp hết hạn (trong vòng 30 ngày)
     */
    private Long expiringLots;
    
    /**
     * Tổng số lot đã hết hạn
     */
    private Long expiredLots;
    
    /**
     * Tổng số lượng hàng hóa
     */
    private Double totalQuantity;
    
    /**
     * Tổng số lượng hàng hóa khả dụng
     */
    private Double totalAvailableQuantity;
    
    /**
     * Tổng giá trị hàng hóa
     */
    private BigDecimal totalValue;
    
    /**
     * Tổng giá trị hàng hóa khả dụng
     */
    private BigDecimal totalAvailableValue;
    
    /**
     * Thống kê theo site
     */
    private Map<String, SiteStatistics> siteStatistics;
    
    /**
     * Thống kê theo warehouse
     */
    private Map<String, WarehouseStatistics> warehouseStatistics;
    
    /**
     * Thống kê theo item
     */
    private Map<String, ItemStatistics> itemStatistics;
    
    /**
     * Thống kê theo trạng thái
     */
    private Map<String, Long> statusStatistics;
    
    /**
     * Thống kê theo tháng (số lot được tạo)
     */
    private Map<String, Long> monthlyCreationStatistics;
    
    /**
     * DTO cho thống kê theo site
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SiteStatistics {
        private String siteName;
        private Long totalLots;
        private Double totalQuantity;
        private BigDecimal totalValue;
        private Long activeLots;
        private Long closedLots;
    }
    
    /**
     * DTO cho thống kê theo warehouse
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WarehouseStatistics {
        private String warehouseName;
        private String siteName;
        private Long totalLots;
        private Double totalQuantity;
        private BigDecimal totalValue;
        private Long activeLots;
        private Long closedLots;
    }
    
    /**
     * DTO cho thống kê theo item
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemStatistics {
        private String itemCode;
        private String itemName;
        private Long totalLots;
        private Double totalQuantity;
        private BigDecimal totalValue;
        private Double averageUnitCost;
        private Long activeLots;
        private Long closedLots;
    }
}

