package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * Request DTO cho LotMaster
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMasterRequest {

    // Từ ItemTransaction
    private Long id;
    private String code;
    private Long invHeader;
    private String transType;
    private Long itemId;
    private String itemCode;

    private Long toSiteId;
    private Long toWarehouseId;
    private Long fromSiteId;
    private Long fromWarehouseId;
    private Long siteId;
    private Long warehouseId;


    private Double quantity;
    private String unit;
    private Double cost;
    private BigDecimal totalAmount;
    private String state;
    // Từ Item
    private String itemName;
    private String itemDescription;
    private Integer shelfLife;
    private String itemUnit;
    // Từ InvHeader (nếu cần)
    private Date transDate;
    private String invoiceNo;
    private String invHeaderCode;
}
