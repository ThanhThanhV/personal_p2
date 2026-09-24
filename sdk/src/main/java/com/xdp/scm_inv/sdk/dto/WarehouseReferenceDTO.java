package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Một dòng danh sách kho kèm site và vị trí kho khớp điều kiện")
public record WarehouseReferenceDTO(
        @Schema(description = "ID site", example = "1001") Long siteId,
        @Schema(description = "Mã site", example = "SITE-HCM") String siteCode,
        @Schema(description = "Tên site", example = "Chi nhánh HCM") String siteName,
        @Schema(description = "ID kho", example = "2001") Long warehouseId,
        @Schema(description = "Mã kho", example = "WH-HCM") String warehouseCode,
        @Schema(description = "Tên kho", example = "Kho HCM") String warehouseName,
        @Schema(description = "ID vị trí kho", example = "3001") Long locationId,
        @Schema(description = "Mã vị trí kho", example = "BIN-A01") String locationCode,
        @Schema(description = "Tên vị trí kho", example = "Ô A01") String locationName
) {
}