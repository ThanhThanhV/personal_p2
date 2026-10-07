package com.xdp.inv.report.goods_receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(
    description =
        "Trang bảng kê phiếu nhập; phân trang theo phiếu và trả đủ details trong cùng response")
public record GoodsReceiptReportResponse(
        @Schema(description = "Các phiếu trong trang, mỗi phiếu đã chứa toàn bộ details")
        List<GoodsReceiptReportHeader> content,

        @Schema(description = "Trang hiện tại, bắt đầu từ 0")
        int page,

        @Schema(description = "Số phiếu mỗi trang")
        int size,

        @Schema(description = "Tổng số phiếu thỏa bộ lọc")
        long totalElements,

        @Schema(description = "Tổng số trang")
        long totalPages
) {}
