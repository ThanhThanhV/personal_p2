package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

/**
 * Response DTO cho việc tách lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotSplitResponse {

    private Date splitDate;
    private List<SourceLotInfo> sourceLots;
    private List<SplitLotInfo> newLots;
    
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SourceLotInfo {
        private Long sourceLotId;
        private String sourceLotCode;
        private Double originalQuantity;
        private Double remainingQuantity;
        private String unit;
        private Double splitQuantity;
        private Double splitPercentage;
    }
    
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SplitLotInfo {
        private Long lotId;
        private String lotCode;
        private Double quantity;
        private String unit;
        private Long siteId;
        private Long warehouseId;
        private String note;
        private List<Long> sourceLotIds; // Danh sách các lot gốc đã tách
        private SplitType splitType;
        private Double percentage; // Nếu tách theo percent
    }

    public enum SplitType {
        UNIT,      // Tách theo số lượng cụ thể
        PERCENT    // Tách theo tỷ lệ phần trăm
    }
}
