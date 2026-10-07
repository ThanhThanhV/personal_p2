package com.xdp.inv.report.shift_handover.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Cấp danh mục cần lấy: ZONE khu vực, RACK kệ, CELL ô/hàng vị trí; ROW là tên tương thích cùng cấp")
public enum ShiftHandoverLocationLevel {
    ZONE, RACK, CELL, ROW
}
