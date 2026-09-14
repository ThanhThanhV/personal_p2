package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

/** Cac chieu nguon va dich cua mot giao dich di chuyen ton kho. */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PROTECTED)
@Schema(name = "InventoryMovementDTO", description = "Các chiều vị trí nguồn và vị trí đích của giao dịch kho")
public class InventoryMovementDTO extends InventoryDimensionDTO {

    @Schema(description = "ID site đích; chỉ có với giao dịch di chuyển", example = "302")
    Long toSiteId;

    @Schema(description = "Mã site đích; chỉ có với giao dịch di chuyển", example = "HCM")
    String toSiteCode;

    @Schema(description = "Tên site đích; chỉ có với giao dịch di chuyển", example = "Chi nhánh Hồ Chí Minh")
    String toSiteName;

    @Schema(description = "ID kho đích; chỉ có với giao dịch di chuyển", example = "402")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích; chỉ có với giao dịch di chuyển", example = "WH-B")
    String toWarehouseCode;

    @Schema(description = "Tên kho đích; chỉ có với giao dịch di chuyển", example = "Kho Hồ Chí Minh")
    String toWarehouseName;

    @Schema(description = "ID vị trí đích; chỉ có với giao dịch di chuyển", example = "502")
    Long toLocationId;

    @Schema(description = "Mã vị trí đích; chỉ có với giao dịch di chuyển", example = "B-02-01")
    String toLocationCode;

    @Schema(description = "Tên vị trí đích; chỉ có với giao dịch di chuyển", example = "Kệ B - Tầng 02")
    String toLocationName;

    @Schema(description = "ID lô đích; chỉ có với giao dịch di chuyển", example = "202")
    Long toLotId;

    @Schema(description = "Mã lô đích; chỉ có với giao dịch di chuyển", example = "LOT-B")
    String toLotCode;
}
