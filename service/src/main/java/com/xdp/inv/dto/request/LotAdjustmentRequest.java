package com.xdp.inv.dto.request;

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
     * ID của lot cần điều chỉnh
     */
    private Long lotId;
    
    /**
     * Số lượng điều chỉnh (dương = tăng, âm = giảm)
     */
    private Double quantity;
    
    /**
     * Lý do điều chỉnh
     */
    private String reason;
    
    /**
     * Ghi chú bổ sung
     */
    private String note;
}

