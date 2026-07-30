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
    @Schema(description = "All kho")
    private boolean allWarehouse;
    @Schema(description = "Mã kho hàng")
    private Long warehouseId;
    @Schema(description = "ID Kiểm kê")
    private Long auditId;
    @Schema(description = "Lots")
    private Set<Long> lots;
}
