package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Số dư số lượng và giá trị theo kỳ tính giá")
public class PricingBalanceResponse {

    @Schema(description = "ID bản ghi")
    private Long id;

    @Schema(description = "Cấp tổng hợp giá")
    private String level;

    @Schema(description = "ID cấu hình tính giá")
    private Long pricingConfigId;

    @Schema(description = "Phương pháp tính giá")
    private String pricingMethod;

    @Schema(description = "Kỳ tính giá")
    private String period;

    @Schema(description = "Mã hàng hóa lấy từ MD")
    private String itemCode;

    @Schema(description = "Mã nhà máy hoặc chi nhánh lấy từ MD")
    private String siteCode;

    @Schema(description = "Mã kho lấy từ MD")
    private String warehouseCode;

    @Schema(description = "Mã lô hàng")
    private String lotCode;

    @Schema(description = "Đơn vị tính của dòng")
    private String unit;

    @Schema(description = "Số lượng tồn đầu kỳ")
    private BigDecimal openingQty;

    @Schema(description = "Giá trị tồn đầu kỳ")
    private BigDecimal openingAmount;

    @Schema(description = "Số lượng nhập trong kỳ")
    private BigDecimal receiptQty;

    @Schema(description = "Giá trị nhập trong kỳ")
    private BigDecimal receiptAmount;

    @Schema(description = "Số lượng xuất trong kỳ")
    private BigDecimal issueQty;

    @Schema(description = "Giá trị xuất trong kỳ")
    private BigDecimal issueAmount;

    @Schema(description = "Giá vốn bình quân")
    private BigDecimal averageCost;

    @Schema(description = "Số lượng tồn cuối kỳ")
    private BigDecimal closingQty;

    @Schema(description = "Giá trị tồn cuối kỳ")
    private BigDecimal closingAmount;

    @Schema(description = "Số lượng điều chuyển đến trong kỳ")
    private BigDecimal transferInQty;

    @Schema(description = "Giá trị điều chuyển đến trong kỳ")
    private BigDecimal transferInAmount;

    @Schema(description = "Số lượng điều chuyển đi trong kỳ")
    private BigDecimal transferOutQty;

    @Schema(description = "Giá trị điều chuyển đi trong kỳ")
    private BigDecimal transferOutAmount;

    @Schema(description = "Số lượng điều chỉnh tăng trong kỳ")
    private BigDecimal adjustInQty;

    @Schema(description = "Giá trị điều chỉnh tăng trong kỳ")
    private BigDecimal adjustInAmount;

    @Schema(description = "Số lượng điều chỉnh giảm trong kỳ")
    private BigDecimal adjustOutQty;

    @Schema(description = "Giá trị điều chỉnh giảm trong kỳ")
    private BigDecimal adjustOutAmount;

    @Schema(description = "ID hàng hóa trong MD", hidden = true)
    @JsonIgnore
    private Long itemId;

    @Schema(description = "ID nhà máy hoặc chi nhánh trong MD", hidden = true)
    @JsonIgnore
    private Long siteId;

    @Schema(description = "ID kho trong MD", hidden = true)
    @JsonIgnore
    private Long warehouseId;

    /**
     * Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD.
     */
    public PricingBalanceResponse(
            Long id, String level, Long pricingConfigId, String pricingMethod, String period, String lotCode,
            String unit, BigDecimal openingQty, BigDecimal openingAmount, BigDecimal receiptQty,
            BigDecimal receiptAmount, BigDecimal issueQty, BigDecimal issueAmount, BigDecimal averageCost,
            BigDecimal closingQty, BigDecimal closingAmount, BigDecimal transferInQty, BigDecimal transferInAmount,
            BigDecimal transferOutQty, BigDecimal transferOutAmount, BigDecimal adjustInQty,
            BigDecimal adjustInAmount, BigDecimal adjustOutQty, BigDecimal adjustOutAmount, Long itemId,
            Long siteId, Long warehouseId) {
        this.id = id;
        this.level = level;
        this.pricingConfigId = pricingConfigId;
        this.pricingMethod = pricingMethod;
        this.period = period;
        this.lotCode = lotCode;
        this.unit = unit;
        this.openingQty = openingQty;
        this.openingAmount = openingAmount;
        this.receiptQty = receiptQty;
        this.receiptAmount = receiptAmount;
        this.issueQty = issueQty;
        this.issueAmount = issueAmount;
        this.averageCost = averageCost;
        this.closingQty = closingQty;
        this.closingAmount = closingAmount;
        this.transferInQty = transferInQty;
        this.transferInAmount = transferInAmount;
        this.transferOutQty = transferOutQty;
        this.transferOutAmount = transferOutAmount;
        this.adjustInQty = adjustInQty;
        this.adjustInAmount = adjustInAmount;
        this.adjustOutQty = adjustOutQty;
        this.adjustOutAmount = adjustOutAmount;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
    }

    public PricingBalanceResponse(Long id, Long itemId, Long siteId, Long warehouseId, BigDecimal averageCost) {
        this.id = id;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.averageCost = averageCost;
    }

}
