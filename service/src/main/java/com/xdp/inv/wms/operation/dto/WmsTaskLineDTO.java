package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS Warehouse Execution Task Line Detail")
public class WmsTaskLineDTO {

    @Schema(description = "Line ID", example = "1002300100")
    private Long id;

    private Long siteId;

    private String siteCode;

    private Long warehouseId;

    private String warehouseCode;

    @Schema(description = "Parent Task ID", example = "1002300099")
    private Long taskId;

    @Schema(description = "Item/Material Code", example = "ITEM-PLASTIC-PP")
    private String itemCode;

    @Schema(description = "Item/Material Name", example = "Hạt nhựa PP nguyên sinh")
    private String itemName;

    @Schema(description = "Lot code", example = "LOT2026-PP-01")
    private String lotCode;

    @Schema(description = "Source location code (where to pick from)", example = "LOC-RECEIVING")
    private String fromLocationCode;

    @Schema(description = "Target location code (where to put away to)", example = "LOC-ZONE-A-RACK-01")
    private String toLocationCode;

    @Schema(description = "Planned quantity", example = "100.00")
    private BigDecimal quantity;

    @Schema(description = "Actual executed quantity", example = "80.00")
    private BigDecimal executedQuantity;

    @Schema(description = "Unit of measure", example = "KG")
    private String unit;

    @Schema(description = "Reference type (e.g. REQ-GR, GR, PO)", example = "REQ-GR")
    private String refType;

    @Schema(description = "Reference header code", example = "REQ-GR-2026-0001")
    private String refHeaderCode;

    @Schema(description = "Reference detail line ID", example = "1002300099")
    private Long refId;

    @Schema(description = "Line status (NEW, COMPLETED, CANCELLED)", example = "NEW")
    private String state;
}
