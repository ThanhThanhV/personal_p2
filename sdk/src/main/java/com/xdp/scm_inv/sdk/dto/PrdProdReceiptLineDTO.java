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

    @Schema(description = "ID dòng giao dịch kho")
    private Long transactionId;

    @Schema(description = "ID đầu phiếu kho")
    private Long headerId;

    @Schema(description = "Mã phiếu nhập kho")
    private String grCode;

    @Schema(description = "Loại giao dịch")
    private String transType;

    @Schema(description = "Trạng thái bản ghi hoặc chứng từ")
    private Integer status;

    @Schema(description = "Thời điểm giao dịch")
    private Instant transDate;

    @Schema(description = "Ngày chứng từ")
    private Instant documentDate;

    @Schema(description = "ID lệnh sản xuất")
    private Long prdOrdId;

    @Schema(description = "Mã lệnh sản xuất")
    private String prdOrdCode;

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

    @Schema(description = "Đơn giá vốn của dòng")
    private BigDecimal unitCost;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public PrdProdReceiptLineDTO(
            Long transactionId, Long headerId, String grCode, String transType, Integer status, Instant transDate,
            Instant documentDate, Long prdOrdId, String prdOrdCode, Long itemId, BigDecimal quantity, String unit,
            Long siteId, Long warehouseId, BigDecimal unitCost) {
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
        this.quantity = quantity;
        this.unit = unit;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.unitCost = unitCost;
    }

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
