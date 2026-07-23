package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "WMS Planning Request Search Payload")
public class WmsRequestSearchDTO {

    @Schema(description = "Keyword search (code, refCode, description)", example = "REQ")
    private String keyword;

    @Schema(description = "Request type (REQ-GR, REQ-GI, REQ-TRN)", example = "REQ-GR")
    private String type;

    @Schema(description = "Workflow status (1: APPROVED, 2: PENDING, etc.)", example = "2")
    private Integer status;
}
