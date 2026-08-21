package com.xdp.inv.report.goods_receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Tài khoản và số tiền hạch toán của một dòng vật tư")
public record GoodsReceiptAccountEntry(
        @Schema(description = "Mã tài khoản", example = "1561")
        String accountCode,
        @Schema(description = "Số tiền hạch toán của tài khoản")
        BigDecimal amount
) { }
