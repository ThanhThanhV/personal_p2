package com.xdp.inv.report.slow_moving.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "Dòng báo cáo hàng hóa, vật tư chậm luân chuyển")
public record SlowMovingItemsRow(
        @Schema(description = "Số thứ tự dòng báo cáo")
        Integer no,

        @Schema(description = "ID hàng hóa/vật tư")
        Long itemId,

        @Schema(description = "Mã hàng hóa/vật tư")
        String itemCode,

        @Schema(description = "Tên hàng hóa/vật tư")
        String itemName,

        @Schema(description = "Ngày xuất kho gần nhất; null nếu chưa từng xuất")
        LocalDate lastOutboundDate,

        @Schema(
            description =
                "Số ngày từ lần xuất gần nhất đến ngày báo cáo; null nếu chưa từng xuất")
        Integer slowDays,

        @Schema(description = "Đơn vị tính")
        String unit,

        @Schema(description = "Số lượng tồn cuối ngày báo cáo")
        BigDecimal quantity,

        @Schema(description = "Giá trị tồn cuối ngày báo cáo")
        BigDecimal amount,

        @Schema(description = "Trạng thái: NEVER_ISSUED hoặc SLOW_MOVING")
        String status
) {}
