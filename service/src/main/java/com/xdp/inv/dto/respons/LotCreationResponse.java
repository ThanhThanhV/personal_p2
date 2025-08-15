package com.xdp.inv.dto.respons;

import com.xdp.inv.model.LotDetail;
import com.xdp.inv.model.LotMaster;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotCreationResponse {
    
    private Long invHeaderId;
    private String invHeaderCode;
    private Date transDate;
    private List<LotInfo> lots;
    private int totalLotsCreated;
    
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LotInfo {
        private Long lotMasterId;
        private String lotCode;
        private Long itemId;
        private String itemCode;
        private Double quantity;
        private String unit;
        private Date receiverDate;
        private Date expiredDate;
        private Long siteId;
        private Long warehouseId;
        private LotDetailInfo lotDetail;
    }
    
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LotDetailInfo {
        private Long lotDetailId;
        private Date transDate;
        private Double quality;
        private String invoiceNo;
        private String unit;
    }
}
