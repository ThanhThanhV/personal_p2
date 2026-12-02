package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvReceiptTransactionDTO {
    private Long id;
    private Long headerId;
    private String headerCode;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private String unit;
    private BigDecimal quantity;
    private BigDecimal invoiceUsedQuantity;
    private BigDecimal remainQuantity;
    private BigDecimal unitCost;
    private BigDecimal totalAmount;
    private Long warehouseId;
    private Long siteId;
    private String poHeaderCode;
    private String grHeaderCode;
    private String soHeaderCode;
    private String doHeaderCode;
    private String description;
    private Boolean isDiscountItem;
}
