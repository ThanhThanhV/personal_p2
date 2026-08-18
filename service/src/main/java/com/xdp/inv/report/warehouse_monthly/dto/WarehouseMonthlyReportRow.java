package com.xdp.inv.report.warehouse_monthly.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "Một dòng báo cáo nhập-xuất-tồn theo các chiều người dùng lựa chọn")
public record WarehouseMonthlyReportRow(
        LocalDate monthDate,
        Long siteId,
        @Schema(description = "Mã nhà máy")
        String siteCode,
        @Schema(description = "Tên nhà máy")
        String siteName,
        Long warehouseId,
        @Schema(description = "Mã kho")
        String warehouseCode,
        @Schema(description = "Tên kho")
        String warehouseName,
        String locationType,
        Long locationId,
        @Schema(description = "Mã vị trí kho")
        String locationCode,
        @Schema(description = "Tên vị trí kho")
        String locationName,
        Long itemId,
        @Schema(description = "Mã hàng hóa")
        String itemCode,
        @Schema(description = "Tên hàng hóa")
        String itemName,
        @Schema(description = "ID loại hàng hóa")
        Long goodsTypeId,
        @Schema(description = "Mã loại hàng hóa, category type goods-type")
        String goodsTypeCode,
        @Schema(description = "Tên loại hàng hóa")
        String goodsTypeName,
        @Schema(description = "ID nhóm hàng hóa")
        Long goodsGroupId,
        @Schema(description = "Mã nhóm hàng hóa, category type goods-group")
        String goodsGroupCode,
        @Schema(description = "Tên nhóm hàng hóa")
        String goodsGroupName,
        @Schema(description = "Mã đơn vị tính")
        String unit,
        @Schema(description = "Tên đơn vị tính")
        String unitName,
        BigDecimal openingQty,
        BigDecimal openingAmount,
        BigDecimal importQty,
        BigDecimal importAmount,
        BigDecimal exportQty,
        BigDecimal exportAmount,
        BigDecimal closingQty,
        BigDecimal closingAmount,
        BigDecimal averageCost
) {
}
