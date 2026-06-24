package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditQuantityRequest {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "Số lượng giao dịch")
    private Double quantity;
    @Schema(description = "Reason")
    private String reason;
}
