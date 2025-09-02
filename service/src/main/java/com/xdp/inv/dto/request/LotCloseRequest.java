package com.xdp.inv.dto.request;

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
     * ID của lot cần đóng
     */
    private Long lotId;
    
    /**
     * Lý do đóng lot
     */
    private String reason;
    
    /**
     * Ghi chú bổ sung
     */
    private String note;
    
    /**
     * Ngày đóng lot (nếu không có thì lấy ngày hiện tại)
     */
    private String closeDate;
}

