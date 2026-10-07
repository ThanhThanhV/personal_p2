package com.xdp.inv.report.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Tổng cộng của toàn bộ kết quả sau bộ lọc, không phụ thuộc trang hiện tại")
public record InventoryBalanceReportTotal(
        @Schema(description = "Tổng số lượng tồn đầu kỳ")
        BigDecimal openingQty,

        @Schema(description = "Tổng giá trị tồn đầu kỳ")
        BigDecimal openingAmount,

        @Schema(description = "Tổng số lượng nhập trong kỳ")
        BigDecimal importQty,

        @Schema(description = "Tổng giá trị nhập trong kỳ")
        BigDecimal importAmount,

        @Schema(description = "Tổng số lượng xuất trong kỳ")
        BigDecimal exportQty,

        @Schema(description = "Tổng giá trị xuất trong kỳ")
        BigDecimal exportAmount,

        @Schema(description = "Tổng số lượng tồn cuối kỳ")
        BigDecimal closingQty,

        @Schema(description = "Tổng giá trị tồn cuối kỳ")
        BigDecimal closingAmount,

        @Schema(
            description =
                "True khi kết quả chứa nhiều đơn vị; tổng số lượng khi đó chỉ mang tính kỹ thuật")
        boolean mixedUnits
) {}
