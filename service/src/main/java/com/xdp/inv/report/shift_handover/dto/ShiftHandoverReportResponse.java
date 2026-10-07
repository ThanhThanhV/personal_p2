package com.xdp.inv.report.shift_handover.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(description = "Trang bàn giao ca; totals giữ nguyên khi yêu cầu trang vượt kết quả")
public record ShiftHandoverReportResponse(
        @Schema(description = "Bắt đầu ca, bao gồm") Instant fromDate,

        @Schema(description = "Kết thúc ca, không bao gồm") Instant toDate,

        @Schema(description = "Dòng biến động trong trang, không phải số dư đầu/cuối ca") List<ShiftHandoverReportRow> content,

        @Schema(description = "Tổng toàn tập phù hợp, không chỉ trang hiện tại") ShiftHandoverReportTotal totals,

        @Schema(description = "Tổng số dòng chi tiết thỏa bộ lọc") long totalElements,

        @Schema(description = "Trang hiện tại, bắt đầu 0") int page,

        @Schema(description = "Số dòng chi tiết trên trang") int size,

        @Schema(description = "Tổng số trang") long totalPages
) {
}
