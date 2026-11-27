package com.xdp.inv.report.inventory_alert.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Một dòng cảnh báo số lượng tồn kho")
public record InventoryAlertReportRow(
        @Schema(description = "Số thứ tự")
        Integer no,

        @Schema(description = "ID vật tư")
        Long itemId,

        @Schema(description = "Mã vật tư")
        String itemCode,

        @Schema(description = "Tên vật tư")
        String itemName,

        @Schema(description = "Mã đơn vị tính cơ sở")
        String unit,

        @Schema(description = "Tên đơn vị tính; hiện fallback về mã nếu master data không có")
        String unitName,

        @Schema(description = "Số lượng tồn cuối ngày báo cáo")
        BigDecimal quantity,

        @Schema(description = "Số lượng tồn tối thiểu")
        BigDecimal minimumQuantity,

        @Schema(description = "Số lượng tồn tối đa")
        BigDecimal maximumQuantity,

        @Schema(description = "Giá trị tồn cuối ngày báo cáo")
        BigDecimal amount
) {

    public InventoryAlertReportRow(Integer no, Long itemId, String unit, BigDecimal quantity,
            BigDecimal minimumQuantity, BigDecimal maximumQuantity, BigDecimal amount) {
        this(no, itemId, null, null, unit, unit, quantity, minimumQuantity, maximumQuantity, amount);
    }
}
