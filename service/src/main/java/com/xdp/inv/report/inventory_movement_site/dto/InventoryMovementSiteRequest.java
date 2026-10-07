package com.xdp.inv.report.inventory_movement_site.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc báo cáo xuất nhập tồn theo site")
public class InventoryMovementSiteRequest {

    @NotNull
    @Schema(
        description = "Thời điểm bắt đầu kỳ (inclusive)",
        example = "2026-01-01T00:00:00+07:00",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant fromDate;

    @NotNull
    @Schema(
        description = "Thời điểm kết thúc kỳ (exclusive)",
        example = "2026-02-01T00:00:00+07:00",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant toDate;

    @Schema(description = "Danh sách mã site cần lọc (bỏ trống = tất cả)")
    private List<String> siteCodes;

    @Schema(description = "Danh sách mã vật tư / hàng hóa cần lọc (bỏ trống = tất cả)")
    private List<String> itemCodes;
}
