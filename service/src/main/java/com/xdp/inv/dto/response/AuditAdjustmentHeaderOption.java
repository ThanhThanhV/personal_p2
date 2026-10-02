package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record AuditAdjustmentHeaderOption(
        Long auditId, String auditCode, String name, String period, Long siteId, Long warehouseId,
        Long locationId, String locationCode, String locationName,
        @Schema(description = "Số dòng đúng bộ lọc còn hạn mức điều chỉnh; không cộng số lượng khác đơn vị") int eligibleDetailCount) {
}
