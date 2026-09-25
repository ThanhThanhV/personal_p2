package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/** Dong GR-PROD cap transaction phuc vu MRP tinh gia thanh va doi soat LSX. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Dòng nhập thành phẩm/BTP liên kết trực tiếp với lệnh sản xuất")
public class PrdProdReceiptLineDTO {

    private Long transactionId;
    private Long headerId;
    private String grCode;
    private String transType;
    private Integer status;
    private Instant transDate;
    private Instant documentDate;
    private Long prdOrdId;
    private String prdOrdCode;
    private boolean canceled;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private BigDecimal quantity;
    private String unit;
    private Long siteId;
    private Long warehouseId;
    private BigDecimal unitCost;

    public PrdProdReceiptLineDTO(
            Long transactionId,
            Long headerId,
            String grCode,
            String transType,
            Integer status,
            Instant transDate,
            Instant documentDate,
            Long prdOrdId,
            String prdOrdCode,
            Long itemId,
            String itemCode,
            String itemName,
            BigDecimal quantity,
            String unit,
            Long siteId,
            Long warehouseId,
            BigDecimal unitCost
    ) {
        this.transactionId = transactionId;
        this.headerId = headerId;
        this.grCode = grCode;
        this.transType = transType;
        this.status = status;
        this.transDate = transDate;
        this.documentDate = documentDate;
        this.prdOrdId = prdOrdId;
        this.prdOrdCode = prdOrdCode;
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
