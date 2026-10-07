package com.xdp.inv.report.stock_card.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc báo cáo thẻ kho / sổ chi tiết vật tư")
public class StockCardRequest {

    @NotNull
    @Schema(
        description = "Thời điểm bắt đầu kỳ (inclusive)",
        example = "2026-07-01T00:00:00+07:00",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant fromDate;

    @NotNull
    @Schema(
        description = "Thời điểm kết thúc kỳ (exclusive)",
        example = "2026-08-01T00:00:00+07:00",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant toDate;

    @NotNull
    @Schema(
        description = "Danh sách mã vật tư / hàng hóa (bắt buộc)",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private List<String> itemCodes;

    @Schema(description = "Danh sách mã site cần lọc (bỏ trống = tất cả site)")
    private List<String> siteCodes;
}
