package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

/**
 * Cac chieu dinh danh phang cua ton kho.
 *
 * <p>Base nay giu nguyen contract itemId, itemCode, siteId... de cac API cu
 * khong bi doi sang cau truc JSON long nhau.</p>
 */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PROTECTED)
@Schema(name = "InventoryDimensionDTO", description = "Các chiều vật tư, lô, site, kho và vị trí kho")
public class InventoryDimensionDTO extends ItemReferenceDTO {

    @Schema(description = "ID lô; null khi vật tư không quản lý lô", example = "201")
    Long lotId;

    @Schema(description = "Mã lô", example = "LOT-2026-001")
    String lotCode;

    @Schema(description = "ID site", example = "301")
    Long siteId;

    @Schema(description = "Mã site", example = "HN")
    String siteCode;

    @Schema(description = "Tên site", example = "Chi nhánh Hà Nội")
    String siteName;

    @Schema(description = "ID kho", example = "401")
    Long warehouseId;

    @Schema(description = "Mã kho", example = "WH-HN-01")
    String warehouseCode;

    @Schema(description = "Tên kho", example = "Kho Hà Nội")
    String warehouseName;

    @Schema(description = "ID vị trí kho", example = "501")
    Long locationId;

    @Schema(description = "Mã vị trí kho", example = "A-01-01")
    String locationCode;

    @Schema(description = "Tên vị trí kho", example = "Kệ A - Tầng 01")
    String locationName;
}
