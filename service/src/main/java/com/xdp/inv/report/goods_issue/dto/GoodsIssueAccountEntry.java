package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Một dòng hạch toán gắn trực tiếp với inv_transaction")
public record GoodsIssueAccountEntry(
        @Schema(description = "ID dòng inv_accounting")
        Long accountingId,

        @Schema(description = "Mã tài khoản")
        String accountCode,

        @Schema(description = "ID segment kế toán")
        String segmentId,

        @Schema(description = "Loại tham chiếu của dòng hạch toán")
        String refType,

        @Schema(description = "Giá trị hạch toán của dòng")
        BigDecimal amount,

        @Schema(description = "Diễn giải hạch toán")
        String description
) {}
