package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * Interface cho thông tin cơ bản của lot
 */
@Schema(name = "LotBasicResponse", description = "Thông tin cơ bản và số lượng khả dụng của lô")
public interface LotBasicResponse {
    @Schema(description = "Định danh lô", example = "1000000000001")
    Long getId();

    @Schema(description = "Đơn vị tính", example = "CAI")
    String getUnit();

    @Schema(description = "Đơn giá của lô", example = "125000.000000")
    BigDecimal getUnitCost();

    @Schema(description = "Tên hiển thị của lô", example = "Lô tháng 09/2026")
    String getName();

    @Schema(description = "Mã lô", example = "LOT-20260918-001")
    String getCode();

    @Schema(description = "Số lượng còn khả dụng", example = "80.000000")
    BigDecimal getAvailable();
}
