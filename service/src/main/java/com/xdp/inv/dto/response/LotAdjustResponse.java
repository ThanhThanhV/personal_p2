package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * Response DTO cho việc điều chỉnh lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotAdjustResponse {
    
    private Long lotId;
    private String lotCode;
    private Double previousQuantity;
    private Double newQuantity;
    private Double adjustmentAmount;
    private String unit;
    private String adjustmentType;
    private String reason;
    private Date adjustDate;
    private String note;
}
