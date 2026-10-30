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
@Schema(description = "Kết quả giá và Nợ/Có. Giá không đổi vẫn có thể sửa accounting còn thiếu từ bản API cũ; "
        + "gửi lại khi cả hai đã đúng thì không tăng version hoặc chụp lại snapshot.")
public class ProductionCostUpdateResult {

    @Schema(description = "Mã phiếu đã xử lý")
    private String invHeaderCode;

    @Schema(description = "Số dòng được bổ sung giá trong lần gọi này")
    private int updatedTransactions;

    @Schema(description = "Số dòng đã được API này cập nhật cùng giá trước đó")
    private int unchangedTransactions;

    @Schema(description = "Số row Nợ/Có thực sự đổi amount; có thể > 0 khi giá dòng đã đúng từ bản API cũ. "
            + "NULL nếu response từ server phiên bản cũ.", example = "2")
    private Integer updatedAccountingRows;

    @Schema(description = "Tổng thành tiền toàn bộ dòng của phiếu sau cập nhật")
    private BigDecimal totalAmount;

    /** Giữ constructor của SDK trước khi bổ sung thống kê kế toán để consumer cũ vẫn tương thích binary. */
    public ProductionCostUpdateResult(String invHeaderCode, int updatedTransactions, int unchangedTransactions,
                                     BigDecimal totalAmount) {
        this(invHeaderCode, updatedTransactions, unchangedTransactions, null, totalAmount);
    }
}
