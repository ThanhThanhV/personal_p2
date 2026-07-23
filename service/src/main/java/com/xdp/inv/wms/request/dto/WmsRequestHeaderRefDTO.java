package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Unified reference header for lookups (supports both WMS Requests and InvAudits)")
public class WmsRequestHeaderRefDTO {
    
    @Schema(description = "Document ID", example = "1002390020")
    private Long id;
    
    @Schema(description = "Document code", example = "REQ-GR-PO-001")
    private String code;
    
    @Schema(description = "Document type (e.g. REQ-GR, REQ-GI, REQ-TRN, REQ-ADJ, AUDIT)", example = "REQ-GR")
    private String type;

    @Schema(description = "Inbound request mode returned as text (DIRECT or PO); FE input accepts 1 or 2", allowableValues = {"DIRECT", "PO"}, example = "PO")
    private String mode;

    @Schema(description = "Warehouse code", example = "WH-RAW-MAT")
    private String warehouseCode;
    
    @Schema(description = "Description/Name", example = "Yêu cầu nhập nhựa PP")
    private String name;
    
    @Schema(description = "Status of document", example = "1")
    private Integer status;

    @Schema(description = "Execution state", example = "IN_PROGRESS")
    private String state;

    @Schema(description = "Number of transaction lines that still have available quantity", example = "3")
    private Integer availableLineCount;

    @Schema(description = "Total quantity still available across transaction lines", example = "125.5")
    private Double availableQuantity;
}
