package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Dòng xuất kho phục vụ sản xuất và đối soát giá thành")
public class GiProdIssueLineDTO {

    @Schema(description = "ID đầu phiếu kho")
    private Long headerId;

    @Schema(description = "Mã phiếu xuất kho")
    private String giCode;

    @Schema(description = "Loại giao dịch")
    private String transType;

    @Schema(description = "Trạng thái bản ghi hoặc chứng từ")
    private Integer status;

    @Schema(description = "Thời điểm giao dịch")
    private Instant transDate;

    @Schema(description = "Ngày chứng từ")
    private Instant documentDate;

    @Schema(description = "ID lệnh sản xuất")
    private Long productionOrderId;

    @Schema(description = "Chứng từ đã được hủy")
    private boolean canceled;

    @Schema(description = "ID hàng hóa trong MD")
    private Long itemId;

    @Schema(description = "Mã hàng hóa lấy từ MD")
    private String itemCode;

    @Schema(description = "Tên hàng hóa lấy từ MD")
    private String itemName;

    @Schema(description = "Số lượng giao dịch theo đơn vị của dòng")
    private BigDecimal quantity;

    @Schema(description = "Đơn vị tính của dòng")
    private String unit;

    @Schema(description = "ID nhà máy hoặc chi nhánh trong MD")
    private Long siteId;

    @Schema(description = "ID kho trong MD")
    private Long warehouseId;

    /** Gia von xuat kho 1 don vi (tu InvTransaction.unitCost). */
    @Schema(description = "Đơn giá vốn của dòng")
    private BigDecimal unitCost;

    /** = quantity x unitCost (tu InvTransaction.totalAmount, khong tu nhan lai o day). */
    @Schema(description = "Tổng giá trị của dòng")
    private BigDecimal totalAmount;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public GiProdIssueLineDTO(
            Long headerId, String giCode, String transType, Integer status, Instant transDate,
            Instant documentDate, Long productionOrderId, Long itemId, BigDecimal quantity, String unit,
            Long siteId, Long warehouseId, BigDecimal unitCost, BigDecimal totalAmount) {
        this.headerId = headerId;
        this.giCode = giCode;
        this.transType = transType;
        this.status = status;
        this.transDate = transDate;
        this.documentDate = documentDate;
        this.productionOrderId = productionOrderId;
        this.itemId = itemId;
        this.quantity = quantity;
        this.unit = unit;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
    }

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
