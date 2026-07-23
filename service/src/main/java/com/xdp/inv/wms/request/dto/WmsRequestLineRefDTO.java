package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS planning request line reference details for UI dropdown/lookup")
public class WmsRequestLineRefDTO {

    @Schema(description = "Source planning line ID", example = "10023000492")
    private Long id;

    @Schema(description = "Target planning line ID (only populated for Transfer - REQ-TRN)", example = "10023000493")
    private Long targetLineId;

    @Schema(description = "Material/Item code", example = "ITEM-PLASTIC-PP")
    private String itemCode;

    @Schema(description = "Material/Item name", example = "Hạt nhựa PP nguyên sinh")
    private String itemName;

    @Schema(description = "Total planning required quantity", example = "100.0")
    private Double reqQuantity;

    @Schema(description = "Executed (already received/issued) quantity", example = "40.0")
    private Double executedQuantity;

    @Schema(description = "Quantity still available to pull into the inventory document", example = "60.0")
    private Double availableQuantity;

    @Schema(description = "Unit of measure", example = "KG")
    private String unit;
    
    @Schema(description = "Source warehouse code (or issuing warehouse)", example = "WH-RAW-MATERIAL")
    private String warehouseCode;

    @Schema(description = "Source warehouse location/bin code", example = "LOC-ZONE-A-RACK-01")
    private String locationCode;

    @Schema(description = "Source lot code", example = "LOT2026-PP-01")
    private String lotCode;
    
    @Schema(description = "Target warehouse code (only populated for Transfer - REQ-TRN)", example = "WH-FINISHED-GOODS")
    private String toWarehouseCode;

    @Schema(description = "Target warehouse location/bin code (only populated for Transfer - REQ-TRN)", example = "LOC-ZONE-B-RACK-02")
    private String toLocationCode;

    @Schema(description = "Target lot code (only populated for Transfer - REQ-TRN)", example = "LOT2026-PP-01")
    private String toLotCode;
}
