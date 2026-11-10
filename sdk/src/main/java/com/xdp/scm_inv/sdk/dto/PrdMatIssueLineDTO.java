package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Dòng xuất kho nguyên vật liệu liên kết trực tiếp với lệnh sản xuất")
public class PrdMatIssueLineDTO {

    @Schema(description = "ID dòng giao dịch kho", example = "677118891727701")
    private Long transactionId;

    @Schema(description = "ID phiếu xuất kho", example = "677118891727700")
    private Long headerId;

    @Schema(description = "Mã phiếu xuất kho", example = "GI-2026-09-000123")
    private String giCode;

    @Schema(description = "Loại giao dịch kho", example = "GI-PROD")
    private String transType;

    @Schema(description = "Trạng thái phiếu kho", example = "1")
    private Integer status;

    @Schema(description = "Ngày ghi nhận giao dịch")
    private Instant transDate;

    @Schema(description = "Ngày chứng từ")
    private Instant documentDate;

    @Schema(description = "ID lệnh sản xuất MRP", example = "677118891727616")
    private Long prdOrdId;

    @Schema(description = "Mã lệnh sản xuất snapshot tại thời điểm xuất kho", example = "PRO-2026-09-000060")
    private String prdOrdCode;

    @Schema(description = "Phiếu xuất đã có chứng từ hủy", example = "false")
    private boolean canceled;

    @Schema(description = "ID nguyên vật liệu", example = "677118891727620")
    private Long itemId;

    @Schema(description = "Mã nguyên vật liệu", example = "NVL-001")
    private String itemCode;

    @Schema(description = "Tên nguyên vật liệu", example = "Thép tấm")
    private String itemName;

    @Schema(description = "Số lượng đã xuất", example = "10.5")
    private BigDecimal quantity;

    @Schema(description = "Đơn vị tính", example = "KG")
    private String unit;

    @Schema(description = "ID nhà máy/site", example = "137")
    private Long siteId;

    @Schema(description = "ID kho", example = "677118891727630")
    private Long warehouseId;

    @Schema(description = "Đơn giá xuất kho", example = "12500")
    private BigDecimal unitCost;

    @Schema(description = "Thành tiền xuất kho", example = "131250")
    private BigDecimal totalAmount;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public PrdMatIssueLineDTO(
            Long transactionId, Long headerId, String giCode, String transType, Integer status, Instant transDate,
            Instant documentDate, Long prdOrdId, String prdOrdCode, Long itemId, BigDecimal quantity, String unit,
            Long siteId, Long warehouseId, BigDecimal unitCost, BigDecimal totalAmount) {
        this.transactionId = transactionId;
        this.headerId = headerId;
        this.giCode = giCode;
        this.transType = transType;
        this.status = status;
        this.transDate = transDate;
        this.documentDate = documentDate;
        this.prdOrdId = prdOrdId;
        this.prdOrdCode = prdOrdCode;
        this.itemId = itemId;
        this.quantity = quantity;
        this.unit = unit;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
    }

    public PrdMatIssueLineDTO(
            Long transactionId, Long headerId, String giCode, String transType, Integer status,
            Instant transDate, Instant documentDate, Long prdOrdId, String prdOrdCode,
            Long itemId, String itemCode, String itemName, BigDecimal quantity, String unit,
            Long siteId, Long warehouseId, BigDecimal unitCost, BigDecimal totalAmount
    ) {
        this.transactionId = transactionId;
        this.headerId = headerId;
        this.giCode = giCode;
        this.transType = transType;
        this.status = status;
        this.transDate = transDate;
        this.documentDate = documentDate;
        this.prdOrdId = prdOrdId;
        this.prdOrdCode = prdOrdCode;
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
