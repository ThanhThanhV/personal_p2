package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** Payload tra cứu catalog lô theo đúng thời điểm nghiệp vụ của dòng GR. */
@Schema(name = "LotCatalogEligibleRequest", description = "Điều kiện lấy catalog lô có thể chọn cho dòng nhập kho")
public record LotCatalogEligibleRequest(
        @NotNull @Schema(description = "ID Item", requiredMode = Schema.RequiredMode.REQUIRED) Long itemId,
        @NotNull @Schema(description = "ID Site", requiredMode = Schema.RequiredMode.REQUIRED) Long siteId,
        @NotNull @Schema(description = "ID Warehouse", requiredMode = Schema.RequiredMode.REQUIRED) Long warehouseId,
        @Schema(description = "ID Location; bỏ trống để tra cấp Warehouse") Long locationId,
        @NotNull @Schema(description = "Thời điểm nghiệp vụ dạng ISO-8601 Instant; khoảng hiệu lực là [validFrom, validTo)",
                example = "2026-09-15T08:30:00Z", requiredMode = Schema.RequiredMode.REQUIRED) Instant businessTime
) {
}
