package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Trang bảng kê phiếu xuất; phân trang theo inv_header")
public record GoodsIssueReportResponse(
        @Schema(
            description =
                "Các phiếu trong trang, mỗi phiếu chứa toàn bộ giao dịch, lô và hạch toán")
        List<GoodsIssueReportHeader> content,

        @Schema(description = "Trang hiện tại, bắt đầu từ 0", example = "0")
        int page,

        @Schema(description = "Số phiếu mỗi trang", example = "10")
        int size,

        @Schema(description = "Tổng số phiếu thỏa bộ lọc")
        long totalElements,

        @Schema(description = "Tổng số trang")
        long totalPages
) {}
