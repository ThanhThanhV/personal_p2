package com.xdp.scm_inv.sdk.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 1 dong xuat kho NVL cho san xuat (GI-PROD) trong 1 ky - dung cho cum Gia thanh mrp-service
 * (RPT-04 "Bao cao xuat kho NVL theo LSX", SCR-GT-25). Doi xung voi {@link GrProdReceiptLineDTO}
 * (GR-PROD) nhung co them unitCost/totalAmount vi RPT-04 can gia tri xuat kho, khong chi so luong.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Deprecated(since = "2026-09", forRemoval = true)
public class GiProdIssueLineDTO {
    private Long headerId;
    private String giCode;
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

    /** Gia von xuat kho 1 don vi (tu InvTransaction.unitCost). */
    private BigDecimal unitCost;
    /** = quantity x unitCost (tu InvTransaction.totalAmount, khong tu nhan lai o day). */
    private BigDecimal totalAmount;

    public GiProdIssueLineDTO(
            Long headerId, String giCode, String transType, Integer status,
            Instant transDate, Instant documentDate, Long productionOrderId,
            Long itemId, String itemCode, String itemName, BigDecimal quantity, String unit,
            Long siteId, Long warehouseId, BigDecimal unitCost, BigDecimal totalAmount
    ) {
        this.headerId = headerId;
        this.giCode = giCode;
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
        this.totalAmount = totalAmount;
    }
}
