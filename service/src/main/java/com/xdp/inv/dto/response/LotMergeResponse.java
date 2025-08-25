package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

/**
 * Response DTO cho việc merge lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMergeResponse {
    
    private Long targetLotId;
    private String targetLotCode;
    private Double totalQuantity;
    private String unit;
    private Long siteId;
    private Long warehouseId;
    private Date mergeDate;
    private List<MergedLotInfo> sourceLots;
    
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MergedLotInfo {
        private Long lotId;
        private String lotCode;
        private Double quantity;
        private String note;
    }
}
