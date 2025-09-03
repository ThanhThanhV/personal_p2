package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditDetailRequest {
    private boolean allWarehouse;
    private Long warehouseId;
    private Long auditId;
    private Set<Long> lots;
}
