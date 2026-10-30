package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/** Kết quả theo phiếu thực tế, gồm cả các dòng đã có đúng giá ở lần gọi trước. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Kết quả bổ sung giá; các dòng không thay đổi không tạo snapshot hoặc tăng version.")
public class ProductionCostUpdateResult {

    @Schema(description = "Mã phiếu đã xử lý")
    private String invHeaderCode;

    @Schema(description = "Số dòng được bổ sung giá trong lần gọi này")
    private int updatedTransactions;

    @Schema(description = "Số dòng đã được API này cập nhật cùng giá trước đó")
    private int unchangedTransactions;

    @Schema(description = "Tổng thành tiền toàn bộ dòng của phiếu sau cập nhật")
    private BigDecimal totalAmount;
}
