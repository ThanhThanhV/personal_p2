package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "WMS Execution Task Search Criteria Payload")
public class WmsTaskSearchDTO {

    @Schema(description = "Task type (PUT_AWAY, PICKING, TRANSFER)", example = "PUT_AWAY")
    private String taskType;

    @Schema(description = "Task state (NEW, IN_PROGRESS, COMPLETED, CANCELLED)", example = "NEW")
    private String state;

    @Schema(description = "Keyword search (by code, refCode, operatorId)", example = "TSK")
    private String keyword;
}
