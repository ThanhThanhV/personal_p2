package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Unified reference header for lookups (supports both WMS Requests and InvAudits)")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestHeaderRefDTO {

    @Schema(description = "Document ID", example = "1002390020")
    Long id;

    @Schema(description = "Document code", example = "REQ-GR-PO-001")
    String code;

    @Schema(description = "Document type (e.g. REQ-GR, REQ-GI, REQ-TRN, REQ-ADJ, AUDIT)", example = "REQ-GR")
    String type;

    @Schema(description = "Inbound request mode returned as text (DIRECT or PO); FE input accepts 1 or 2", allowableValues = {"DIRECT", "PO"}, example = "PO")
    String mode;

    @Schema(description = "Warehouse code", example = "WH-RAW-MAT")
    String warehouseCode;

    @Schema(description = "Description/Name", example = "Yêu cầu nhập nhựa PP")
    String name;

    @Schema(description = "Status of document", example = "1")
    Integer status;

    @Schema(description = "Execution state", example = "IN_PROGRESS")
    String state;

    @Schema(description = "Number of transaction lines that still have available quantity", example = "3")
    Integer availableLineCount;

    @Schema(description = "Total quantity still available across transaction lines", example = "125.5")
    Double availableQuantity;
}
