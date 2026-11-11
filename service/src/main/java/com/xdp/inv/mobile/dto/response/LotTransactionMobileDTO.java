package com.xdp.inv.mobile.dto.response;

import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Thông tin giao dịch lô trên thiết bị di động")
public class LotTransactionMobileDTO {

    @Schema(description = "Mã lô hàng")
    private String lotCode;

    @Schema(description = "Trạng thái bản ghi hoặc chứng từ")
    private Integer status;

    @Schema(description = "Mã chứng từ")
    private String documentCode;

    @Schema(description = "Ngày chứng từ")
    private Instant documentDate;

    @Schema(description = "Thời điểm giao dịch")
    private Instant transactionDate;

    @Schema(description = "Người tạo")
    private String createdBy;

    @Schema(description = "Tổng giá trị giao dịch lô")
    private BigDecimal totalAmount;

    @Schema(description = "Số lượng lô còn khả dụng")
    private BigDecimal availableQuantity;

    @Schema(description = "Số lượng giao dịch hoặc điều chuyển của lô")
    private BigDecimal transferQuantity;

    @Schema(description = "Đơn giá của lô")
    private BigDecimal unitPrice;

    @Schema(description = "Đơn vị tính của dòng")
    private String unit;

    @Schema(description = "Mã kho lấy từ MD")
    private String warehouseCode;

    @Schema(description = "Mã nhà máy hoặc chi nhánh lấy từ MD")
    private String siteCode;

    @Schema(description = "Mã vị trí lấy từ MD")
    private String locationCode;

    @Schema(description = "ID kho trong MD")
    private Long warehouseId;

    @Schema(description = "ID nhà máy hoặc chi nhánh trong MD")
    private Long siteId;

    @Schema(description = "ID vị trí trong MD; null khi dữ liệu thuộc cấp kho")
    private Long locationId;

    @Schema(description = "Loại tham chiếu nghiệp vụ")
    private String refType;

    @Schema(description = "Mã tham chiếu")
    private String refCode;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotTransactionMobileDTO(
            String lotCode, BigDecimal availableQuantity, BigDecimal transferQuantity, BigDecimal unitPrice,
            String unit, Long warehouseId, Long siteId, Long locationId, String refType, String refCode) {
        this.lotCode = lotCode;
        this.availableQuantity = availableQuantity;
        this.transferQuantity = transferQuantity;
        this.unitPrice = unitPrice;
        this.unit = unit;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.locationId = locationId;
        this.refType = refType;
        this.refCode = refCode;
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotTransactionMobileDTO(
            String lotCode, Integer status, String documentCode, Instant documentDate, Instant transactionDate,
            String createdBy, BigDecimal totalAmount, BigDecimal availableQuantity, BigDecimal transferQuantity,
            BigDecimal unitPrice, String unit, Long warehouseId, Long siteId, Long locationId, String refType,
            String refCode) {
        this.lotCode = lotCode;
        this.status = status;
        this.documentCode = documentCode;
        this.documentDate = documentDate;
        this.transactionDate = transactionDate;
        this.createdBy = createdBy;
        this.totalAmount = totalAmount;
        this.availableQuantity = availableQuantity;
        this.transferQuantity = transferQuantity;
        this.unitPrice = unitPrice;
        this.unit = unit;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.locationId = locationId;
        this.refType = refType;
        this.refCode = refCode;
    }


    public LotTransactionMobileDTO(
            String lotCode,
            BigDecimal availableQuantity,
            BigDecimal transferQuantity,
            BigDecimal unitPrice,
            String unit,
            String warehouseCode,
            String siteCode,
            String locationCode,
            Long warehouseId,
            Long siteId,
            Long locationId,
            String refType,
            String refCode
    ) {
        this.lotCode = lotCode;
        this.availableQuantity = availableQuantity;
        this.transferQuantity = transferQuantity;
        this.unitPrice = unitPrice;
        this.unit = unit;
        this.warehouseCode = warehouseCode;
        this.siteCode = siteCode;
        this.locationCode = locationCode;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.locationId = locationId;
        this.refType = refType;
        this.refCode = refCode;
    }


    public static LotTransactionMobileDTO of(
            LotTransactionDTO dto
    ) {
        return LotTransactionMobileDTO.builder()
                .lotCode(dto.getLotCode())
                .transferQuantity(dto.getQuantity())
                .unitPrice(dto.getUnitCost())
                .unit(dto.getUnit())
                //.sourceWarehouse(dto.getWarehouseCode())
                //.destinationWarehouse(dto.getToWarehouseCode())
                //.location(dto.getLocationCode())
                //.description(dto.getReason())
                .build();
    }
}
