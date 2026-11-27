package com.xdp.inv.warehouse_location.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Một lựa chọn vị trí; dùng ID tránh trùng mã giữa các kho")
@Deprecated(forRemoval = true)
public record WarehouseLocationOption(
        @Schema(description = "ID vị trí") Long id,
        @Schema(description = "Mã vị trí") String code,
        @Schema(description = "Tên vị trí") String name,
        @Schema(description = "Loại ZONE/RACK/ROW; CELL/BIN được coi là ROW") String type,
        @Schema(description = "ID kho") Long warehouseId,
        @Schema(description = "Mã kho") String warehouseCode,
        @Schema(description = "Tên kho") String warehouseName,
        @Schema(description = "ID vị trí cha") Long parentId,
        @Schema(description = "Mã vị trí cha") String parentCode,
        @Schema(description = "Trạng thái danh mục") Integer status
) {}
