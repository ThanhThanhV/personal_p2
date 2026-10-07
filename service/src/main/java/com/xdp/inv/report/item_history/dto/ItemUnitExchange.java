package com.xdp.inv.report.item_history.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Quy tắc quy đổi đơn vị đang hoạt động của hàng hóa")
public record ItemUnitExchange(
        @Schema(description = "ID quy tắc quy đổi")
        Long id,

        @Schema(description = "Đơn vị nguồn", example = "BOX")
        String fromUnit,

        @Schema(description = "Đơn vị đích", example = "PCS")
        String toUnit,

        @Schema(description = "Tỷ lệ quy đổi", example = "12")
        BigDecimal rate,

        @Schema(description = "Quy tắc bị khóa chỉnh sửa")
        Boolean locked
) {}
