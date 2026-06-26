package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO cho việc điều chỉnh số lượng lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotAdjustmentRequest {
    
    /**
     * Mã của lot cần điều chỉnh
     */
    @Schema(description = "Mã lô hàng")
    private String lotCode;
    
    /**
     * Số lượng điều chỉnh (dương = tăng, âm = giảm)
     */
    @Schema(description = "Số lượng giao dịch")
    private Double quantity;
    
    /**
     * Lý do điều chỉnh
     */
    @Schema(description = "Reason")
    private String reason;
    
    /**
     * Ghi chú bổ sung
     */
    @Schema(description = "Note")
    private String note;
}
