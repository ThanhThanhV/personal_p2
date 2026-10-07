package com.xdp.inv.report.slow_moving.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Kết quả phân trang báo cáo hàng hóa, vật tư chậm luân chuyển")
public record SlowMovingItemsResponse(
        @Schema(description = "Các dòng dữ liệu trong trang hiện tại")
        List<SlowMovingItemsRow> content,

        @Schema(description = "Tổng số dòng phù hợp bộ lọc")
        long totalElements,

        @Schema(description = "Trang hiện tại, bắt đầu từ 0")
        int page,

        @Schema(description = "Số dòng mỗi trang")
        int size,

        @Schema(description = "Tổng số trang")
        int totalPages
) {}
