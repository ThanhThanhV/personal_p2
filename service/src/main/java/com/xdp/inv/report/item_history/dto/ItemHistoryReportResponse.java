package com.xdp.inv.report.item_history.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Kết quả báo cáo lịch sử hàng hóa V2 có phân trang")
public record ItemHistoryReportResponse(
        @Schema(description = "Dữ liệu trang hiện tại")
        List<ItemHistoryReportRow> content,

        @Schema(description = "Trang hiện tại, bắt đầu từ 0")
        int page,

        @Schema(description = "Kích thước trang")
        int size,

        @Schema(description = "Tổng số dòng thỏa bộ lọc")
        long totalElements,

        @Schema(description = "Tổng số trang")
        long totalPages
) {}
