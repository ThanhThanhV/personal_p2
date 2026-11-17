package com.xdp.inv.warehouse_location.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Cấp danh mục cần lấy: ZONE khu vực, RACK kệ, CELL ô/hàng vị trí; ROW là tên tương thích cùng cấp")
@Deprecated(forRemoval = true)
public enum WarehouseLocationLevel {
    ZONE, RACK, CELL, ROW
}
