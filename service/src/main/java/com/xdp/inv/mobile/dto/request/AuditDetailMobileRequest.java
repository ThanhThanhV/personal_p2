package com.xdp.inv.mobile.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditDetailMobileRequest {
    @Schema(description = "Lấy toàn bộ lô trong phạm vi nhà máy/kho/vị trí của header kiểm kê")
    private boolean allWarehouse;
    @Schema(description = "Mã kho hàng")
    private Long warehouseId;
    @Schema(description = "ID Kiểm kê")
    private Long auditId;
    @Schema(description = "ID lô cần chọn; bắt buộc và không rỗng khi allWarehouse=false. Lô phải hoạt động và thuộc đúng nhà máy/kho/vị trí của phiếu")
    private Set<Long> lots;
}
