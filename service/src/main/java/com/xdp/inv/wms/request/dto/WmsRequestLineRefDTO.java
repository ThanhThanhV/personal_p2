package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Thông tin dòng yêu cầu WMS dùng cho màn hình chọn nguồn nhập/xuất kho")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestLineRefDTO {

    @Schema(description = "Source planning line ID", example = "10023000492")
    Long id;

    @Schema(description = "Target planning line ID (only populated for Transfer - REQ-TRN)", example = "10023000493")
    Long targetLineId;

    @Schema(description = "Material/Item code", example = "ITEM-PLASTIC-PP")
    String itemCode;

    @Schema(description = "Material/Item name", example = "Hạt nhựa PP nguyên sinh")
    String itemName;

    @Schema(description = "Total planning required quantity", example = "100.0")
    Double reqQuantity;

    @Schema(description = "Executed (already received/issued) quantity", example = "40.0")
    Double executedQuantity;

    @Schema(description = "Quantity still available to pull into the inventory document", example = "60.0")
    Double availableQuantity;

    @Schema(description = "Số lượng của dòng đã được các phiếu GI claim", example = "60.0")
    Double claimedQuantity;

    @Schema(description = "Số lượng của dòng đã thực xuất thành công", example = "40.0")
    Double issuedQuantity;

    @Schema(description = "Số lượng còn lại trên allocation REQ-GI và có thể claim", example = "40.0")
    Double remainingToClaim;

    @Schema(description = "Danh sách ID allocation REQ-GI còn hiệu lực của dòng", example = "[1001001, 1001002]")
    List<Long> allocationIds;

    @Schema(description = "Unit of measure", example = "KG")
    String unit;

    @Schema(description = "Source warehouse code (or issuing warehouse)", example = "WH-RAW-MATERIAL")
    String warehouseCode;

    @Schema(description = "Source warehouse location/bin code", example = "LOC-ZONE-A-RACK-01")
    String locationCode;

    @Schema(description = "Source lot code", example = "LOT2026-PP-01")
    String lotCode;

    @Schema(description = "Target warehouse code (only populated for Transfer - REQ-TRN)", example = "WH-FINISHED-GOODS")
    String toWarehouseCode;

    @Schema(description = "Target warehouse location/bin code (only populated for Transfer - REQ-TRN)", example = "LOC-ZONE-B-RACK-02")
    String toLocationCode;

    @Schema(description = "Target lot code (only populated for Transfer - REQ-TRN)", example = "LOT2026-PP-01")
    String toLotCode;
}
