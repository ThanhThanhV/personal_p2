package com.xdp.inv.report.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(
    description =
        "Một dòng báo cáo nhập-xuất-tồn theo nhà máy, kho, hàng hóa và tùy chọn vị trí")
public record InventoryBalanceReportRow(
        @Schema(description = "ID nhà máy")
        Long siteId,

        @Schema(description = "Mã nhà máy")
        String siteCode,

        @Schema(description = "Tên nhà máy")
        String siteName,

        @Schema(description = "ID kho")
        Long warehouseId,

        @Schema(description = "Mã kho")
        String warehouseCode,

        @Schema(description = "Tên kho")
        String warehouseName,

        @Schema(description = "Loại kho")
        String warehouseType,

        @Schema(description = "Loại vị trí; null khi scope=WAREHOUSE")
        String locationType,

        @Schema(description = "ID vị trí; null khi scope=WAREHOUSE")
        Long locationId,

        @Schema(description = "Mã vị trí")
        String locationCode,

        @Schema(description = "Tên vị trí")
        String locationName,

        @Schema(description = "ID hàng hóa")
        Long itemId,

        @Schema(description = "Mã hàng hóa")
        String itemCode,

        @Schema(description = "Tên hàng hóa")
        String itemName,

        @Schema(description = "ID loại hàng hóa")
        Long goodsTypeId,

        @Schema(description = "Mã loại hàng hóa")
        String goodsTypeCode,

        @Schema(description = "Tên loại hàng hóa")
        String goodsTypeName,

        @Schema(description = "ID nhóm hàng hóa")
        Long goodsGroupId,

        @Schema(description = "Mã nhóm hàng hóa")
        String goodsGroupCode,

        @Schema(description = "Tên nhóm hàng hóa")
        String goodsGroupName,

        @Schema(description = "Phương pháp tính giá của hàng hóa")
        String pricingMethod,

        @Schema(description = "Đơn vị tính cơ sở")
        String unit,

        @Schema(description = "Tên đơn vị tính; fallback về mã nếu master-data không khả dụng")
        String unitName,

        @Schema(description = "Số lượng tồn đầu kỳ")
        BigDecimal openingQty,

        @Schema(description = "Giá trị tồn đầu kỳ")
        BigDecimal openingAmount,

        @Schema(description = "Giá bình quân đầu kỳ = openingAmount/openingQty")
        BigDecimal openingAverageCost,

        @Schema(description = "Số lượng nhập trong kỳ")
        BigDecimal importQty,

        @Schema(description = "Giá trị nhập trong kỳ")
        BigDecimal importAmount,

        @Schema(description = "Số lượng xuất trong kỳ")
        BigDecimal exportQty,

        @Schema(description = "Giá trị xuất trong kỳ")
        BigDecimal exportAmount,

        @Schema(description = "Số lượng tồn cuối kỳ")
        BigDecimal closingQty,

        @Schema(description = "Giá trị tồn cuối kỳ")
        BigDecimal closingAmount,

        @Schema(description = "Giá bình quân cuối kỳ = closingAmount/closingQty")
        BigDecimal closingAverageCost
) {

    /** Dimensions thực tế của checkpoint/history; nhãn danh mục được bổ sung theo lô từ MD. */
    public InventoryBalanceReportRow(Long siteId, Long warehouseId, String locationType,
            Long locationId, Long itemId, String unit) {
        this(siteId, null, null, warehouseId, null, null, null, locationType, locationId,
                null, null, itemId, null, null, null, null, null, null, null, null, null, unit, null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }
}
