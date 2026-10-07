package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * Request DTO cho việc điều chỉnh số lượng lot
 */
@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotAdjustmentRequest {

    /**
     * Mã của lot cần điều chỉnh
     */
    @Schema(description = "Mã lô hàng")
    String lotCode;

    /**
     * Số lượng điều chỉnh (dương = tăng, âm = giảm)
     */
    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    /**
     * Lý do điều chỉnh
     */
    @Schema(description = "Reason")
    String reason;

    /**
     * Ghi chú bổ sung
     */
    @Schema(description = "Note")
    String note;

}
