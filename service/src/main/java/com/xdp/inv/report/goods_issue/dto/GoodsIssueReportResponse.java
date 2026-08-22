package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Trang bảng kê phiếu xuất; phân trang theo inv_header")
public record GoodsIssueReportResponse(
        List<GoodsIssueReportHeader> content,
        int page,
        int size,
        long totalElements,
        long totalPages
) { }
