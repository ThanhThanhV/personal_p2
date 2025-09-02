package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * DTO cho tiêu chí tìm kiếm lot nâng cao
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotAdvancedSearch {
    
    /**
     * Danh sách ID site
     */
    private List<Long> siteIds;
    
    /**
     * Danh sách ID warehouse
     */
    private List<Long> warehouseIds;
    
    /**
     * Danh sách ID item
     */
    private List<Long> itemIds;
    
    /**
     * Danh sách trạng thái
     */
    private List<Integer> statuses;
    
    /**
     * Khoảng thời gian
     */
    private DateRange dateRange;
    
    /**
     * Khoảng số lượng
     */
    private QuantityRange quantityRange;
    
    /**
     * Khoảng giá đơn vị
     */
    private UnitCostRange unitCostRange;
    
    /**
     * Từ khóa tìm kiếm (code, itemCode, itemName)
     */
    private List<String> keywords;
    
    /**
     * Sắp xếp theo trường nào
     */
    private String sortBy;
    
    /**
     * Hướng sắp xếp (ASC, DESC)
     */
    private String sortDirection;
    
    /**
     * Có bao gồm lot đã đóng không
     */
    @Builder.Default
    private Boolean includeClosedLots = false;
    
    /**
     * Có bao gồm lot hết hạn không
     */
    @Builder.Default
    private Boolean includeExpiredLots = false;
    
    /**
     * DTO cho khoảng thời gian
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DateRange {
        private String startDate;
        private String endDate;
        private String dateField; // createDate, receiverDate, expiredDate
    }
    
    /**
     * DTO cho khoảng số lượng
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QuantityRange {
        private Double minQuantity;
        private Double maxQuantity;
    }
    
    /**
     * DTO cho khoảng giá đơn vị
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UnitCostRange {
        private Double minUnitCost;
        private Double maxUnitCost;
    }
}

