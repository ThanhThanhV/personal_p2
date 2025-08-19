package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * Request DTO cho LotMaster
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMasterRequest {
    
    private Long itemId;
    private String itemCode;
    private Long siteId;
    private Long warehouseId;
    private Date receiverDate;
    private Date expiredDate;
    private Double quantity;
    private String unit;
}
