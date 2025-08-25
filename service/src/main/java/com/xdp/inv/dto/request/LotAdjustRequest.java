package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * Request DTO cho việc điều chỉnh lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotAdjustRequest {
    
    private Long lotId;
    private String reason;
    private Date adjustDate;
    private Double quantityAdjustment;
    private String unit;
    private String note;
    private String adjustmentType; // INCREASE, DECREASE, CORRECT
}
