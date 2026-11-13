package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PricingBalanceResponse {

    private Long id;

    private String level;

    private Long pricingConfigId;

    private String pricingMethod;

    private String period;

    private String itemCode;

    private String siteCode;

    private String warehouseCode;

    private String lotCode;

    private String unit;

    private BigDecimal openingQty;

    private BigDecimal openingAmount;

    private BigDecimal receiptQty;

    private BigDecimal receiptAmount;

    private BigDecimal issueQty;

    private BigDecimal issueAmount;

    private BigDecimal averageCost;

    private BigDecimal closingQty;

    private BigDecimal closingAmount;

    private BigDecimal transferInQty;
    private BigDecimal transferInAmount;

    private BigDecimal transferOutQty;
    private BigDecimal transferOutAmount;

    private BigDecimal adjustInQty;
    private BigDecimal adjustInAmount;
    private BigDecimal adjustOutQty;
    private BigDecimal adjustOutAmount;

    private Long itemId;
    private Long siteId;
    private Long warehouseId;

    public PricingBalanceResponse(Long id, Long itemId, Long siteId, Long warehouseId, BigDecimal averageCost){
        this.id = id;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.averageCost = averageCost;
    }
}
