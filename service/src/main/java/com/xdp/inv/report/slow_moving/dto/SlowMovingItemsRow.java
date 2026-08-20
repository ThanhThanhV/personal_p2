package com.xdp.inv.report.slow_moving.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "Dòng báo cáo hàng hóa, vật tư chậm luân chuyển")
public record SlowMovingItemsRow(
        @Schema(description = "Số thứ tự dòng báo cáo")
        Integer no,
        Long itemId, String itemCode, String itemName,
        LocalDate lastOutboundDate,
        Integer slowDays,
        String unit,
        BigDecimal quantity,
        BigDecimal amount,
        String status
) {
}

