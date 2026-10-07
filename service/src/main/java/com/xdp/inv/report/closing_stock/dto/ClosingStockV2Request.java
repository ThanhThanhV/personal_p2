package com.xdp.inv.report.closing_stock.dto;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Schema(description = "Bộ lọc báo cáo tồn cuối kỳ V2 (kết hợp WarehouseMonthlySummary + history)")
public class ClosingStockV2Request extends InventoryBalanceReportRequest {

    @NotNull
    @Schema(
        description = "Thời điểm bắt đầu kỳ (inclusive)",
        example = "2026-08-07T00:00:00+07:00",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant fromDate;

    @NotNull
    @Schema(
        description = "Thời điểm kết thúc kỳ (inclusive, hệ thống tự lấy đến hết ngày)",
        example = "2026-08-15T23:59:59+07:00",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant toDate;
}
