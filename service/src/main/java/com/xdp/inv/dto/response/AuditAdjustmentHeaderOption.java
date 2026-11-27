package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Phiếu kiểm kê còn hạn mức cho phép điều chỉnh")
public record AuditAdjustmentHeaderOption(
        @Schema(description = "ID phiếu kiểm kê")
        Long auditId,

        @Schema(description = "Mã phiếu kiểm kê")
        String auditCode,

        @Schema(description = "Tên phiếu kiểm kê")
        String name,

        @Schema(description = "Kỳ kiểm kê")
        String period,

        @Schema(description = "ID nhà máy hoặc chi nhánh trong MD")
        Long siteId,

        @Schema(description = "ID kho trong MD")
        Long warehouseId,

        @Schema(description = "ID vị trí của đầu phiếu kiểm kê; null khi kiểm kê toàn kho")
        Long locationId,

        @Schema(description = "Mã vị trí lấy từ MD")
        String locationCode,

        @Schema(description = "Tên vị trí lấy từ MD")
        String locationName,

        @Schema(description = "Số dòng đúng bộ lọc còn hạn mức điều chỉnh; không cộng số lượng khác đơn vị")
        int eligibleDetailCount
) {

    public AuditAdjustmentHeaderOption(Long auditId, String auditCode, String name, String period,
            Long siteId, Long warehouseId, Long locationId, int eligibleDetailCount) {
        this(auditId, auditCode, name, period, siteId, warehouseId, locationId, null, null, eligibleDetailCount);
    }
}
