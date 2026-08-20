package com.xdp.inv.report.inventory_alert.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Một dòng báo động tồn kho vật tư")
public record InventoryAlertReportRow(
        @Schema(description = "Số thứ tự") Integer no,
        @Schema(description = "ID vật tư") Long itemId,
        @Schema(description = "Mã vật tư") String itemCode,
        @Schema(description = "Tên vật tư") String itemName,
        @Schema(description = "Mã đơn vị tính") String unit,
        @Schema(description = "Tên đơn vị tính") String unitName,
        @Schema(description = "Số lượng tồn cuối ngày báo cáo") BigDecimal quantity,
        @Schema(description = "Số lượng tồn tối thiểu") BigDecimal minimumQuantity,
        @Schema(description = "Số lượng tồn tối đa") BigDecimal maximumQuantity,
        @Schema(description = "Giá trị tồn cuối ngày báo cáo") BigDecimal amount
) {
}
