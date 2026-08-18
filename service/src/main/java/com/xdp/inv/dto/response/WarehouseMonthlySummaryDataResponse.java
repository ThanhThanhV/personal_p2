package com.xdp.inv.dto.response;

import com.xdp.inv.model.WarehouseMonthlySummary;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Schema(description = "Dòng tổng hợp nhập-xuất-tồn đã chốt của một bucket trong một tháng")
public record WarehouseMonthlySummaryDataResponse(
        Long id,
        Long companyId,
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
        BigDecimal averageCost,
        Boolean closed,
        Instant closedDate
) {
    public static WarehouseMonthlySummaryDataResponse from(
            WarehouseMonthlySummary value,
            String siteCode,
            String siteName,
            String warehouseCode,
            String warehouseName,
            String locationCode,
            String locationName,
            String itemCode,
            String itemName,
            Long goodsTypeId,
            String goodsTypeCode,
            String goodsTypeName,
            Long goodsGroupId,
            String goodsGroupCode,
            String goodsGroupName,
            String unit,
            String unitName
    ) {
        return new WarehouseMonthlySummaryDataResponse(
                value.getId(), value.getCompanyId(), value.getMonthDate(), value.getSiteId(),
                siteCode, siteName, value.getWarehouseId(), warehouseCode, warehouseName,
                value.getLocationType(), value.getLocationId(), locationCode, locationName, value.getItemId(),
                itemCode, itemName, goodsTypeId, goodsTypeCode, goodsTypeName,
                goodsGroupId, goodsGroupCode, goodsGroupName, unit, unitName,
                value.getOpeningQty(), value.getOpeningAmount(), value.getImportQty(),
                value.getImportAmount(), value.getExportQty(), value.getExportAmount(), value.getClosingQty(),
                value.getClosingAmount(), value.getAverageCost(), value.getClosed(), value.getClosedDate());
    }
}
