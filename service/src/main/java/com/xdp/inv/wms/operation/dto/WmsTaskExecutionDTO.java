package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS Warehouse Task Line Execution Confirmation Request")
public class WmsTaskExecutionDTO {

    @Schema(description = "WMS Task Detail Line ID", example = "1002300100", required = true)
    private Long taskDetailId;

    @Schema(description = "Actual location scanned/used by operator", example = "LOC-ZONE-A-RACK-01-BIN-03", required = true)
    private String actualLocationCode;

    @Schema(description = "Actual quantity physically moved", example = "100.00", required = true)
    private BigDecimal actualQuantity;

    @Schema(description = "Operator comments/reasons if discrepancy occurs", example = "Placed in adjacent bin due to space limit")
    private String comments;
}
