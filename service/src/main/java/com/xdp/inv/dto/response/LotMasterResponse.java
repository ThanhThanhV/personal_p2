package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * Response DTO cho LotMaster
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMasterResponse {
    
    private Long id;
    private String code;
    private String itemCode;
    private String itemName;
    private Long itemId;
    private Date receiverDate;
    private Long siteId;
    private Long warehouseId;
    private Date expiredDate;
    private Double quantity;
    private Double available;
    private Double totalAmount;
    private Integer status;
}
