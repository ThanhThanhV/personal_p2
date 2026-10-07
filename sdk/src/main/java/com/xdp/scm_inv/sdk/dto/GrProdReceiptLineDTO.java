package com.xdp.scm_inv.sdk.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;


@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Deprecated(since = "2026-09", forRemoval = true)
public class GrProdReceiptLineDTO {
    private Long headerId;
    private String grCode;
    private String transType;
    private Integer status;
    private Instant transDate;
    private Instant documentDate;
    private Long productionOrderId;

    private boolean canceled;

    private Long itemId;
    private String itemCode;
    private String itemName;
    private BigDecimal quantity;
    private String unit;
    private Long siteId;
    private Long warehouseId;

    /** Gia von hien hanh cua dong nhap kho (tu InvTransaction.unitCost) - dung lam "unitPrice cu"
     *  o mrp-service (B11, SCR-GT-17) truoc khi bi B11 ghi de bang gia thanh z. */
    private BigDecimal unitCost;

    public GrProdReceiptLineDTO(
            Long headerId, String grCode, String transType, Integer status,
            Instant transDate, Instant documentDate, Long productionOrderId,
            Long itemId, String itemCode, String itemName, BigDecimal quantity, String unit,
            Long siteId, Long warehouseId, BigDecimal unitCost
    ) {
        this.headerId = headerId;
        this.grCode = grCode;
        this.transType = transType;
        this.status = status;
        this.transDate = transDate;
        this.documentDate = documentDate;
        this.productionOrderId = productionOrderId;
        this.canceled = false;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.quantity = quantity;
        this.unit = unit;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.unitCost = unitCost;
    }
}
