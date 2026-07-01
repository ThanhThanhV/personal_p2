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
    
    @Schema(description = "Reference type (e.g. PO, SO, PRODUCTION, AUDIT)", example = "PO")
    private String refType;
    
    @Schema(description = "Reference code (original PO/SO code)", example = "PO-2026-0001")
    private String refCode;
    
    @Schema(description = "Warehouse code", example = "WH-RAW-MAT")
    private String warehouseCode;
    
    @Schema(description = "Description/Name", example = "Yêu cầu nhập nhựa PP")
    private String name;
    
    @Schema(description = "Status of document", example = "1")
    private Integer status;
}
