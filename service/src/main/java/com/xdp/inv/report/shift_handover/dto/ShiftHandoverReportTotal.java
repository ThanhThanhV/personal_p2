package com.xdp.inv.report.shift_handover.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

// Tổng là toàn bộ tập đã lọc trước phân trang, không SUM các tổng phiếu lặp ở detail.
// 2 cái + 3 kg: quantity=null/mixedUnits=true; tiền vẫn cộng được nếu cùng tiền tệ công ty.
@Schema(description = "Tổng biến động của toàn ca đã lọc; chưa làm tròn từng dòng trước cộng")
public record ShiftHandoverReportTotal(
        @Schema(description = "Lượng ròng; null khi khác đơn vị hoặc thiếu đơn vị") BigDecimal quantity,

        @Schema(description = "Lượng tăng; null khi khác/thiếu đơn vị") BigDecimal increaseQuantity,

        @Schema(description = "Lượng giảm dạng dương; null khi khác/thiếu đơn vị") BigDecimal decreaseQuantity,

        @Schema(description = "Tiền ròng có dấu") BigDecimal amount,

        @Schema(description = "Tiền định giá ròng") BigDecimal inventoryAmount,

        @Schema(description = "Chênh tiền chứng từ - định giá ròng") BigDecimal costVarianceAmount,

        @Schema(description = "Đơn vị chung của tổng lượng; null nếu không có/có nhiều đơn vị") String unit,

        @Schema(description = "Khác hoặc thiếu đơn vị, không có tổng lượng chung") boolean mixedUnits
) {
}
