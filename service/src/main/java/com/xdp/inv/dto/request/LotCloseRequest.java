package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO cho việc đóng lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotCloseRequest {
    
    /**
     * Mã của lot cần đóng
     */
    @Schema(description = "Mã lô hàng")
    private String lotCode;
    
    /**
     * Lý do đóng lot
     */
    @Schema(description = "Reason")
    private String reason;
    
    /**
     * Ghi chú bổ sung
     */
    @Schema(description = "Note")
    private String note;
    
    /**
     * Ngày đóng lot (nếu không có thì lấy ngày hiện tại)
     */
    @Schema(description = "Close ngày")
    private String closeDate;
}
