package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * Response DTO cho InvAuditDetail
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvAuditDetailResponse {
    
    private Long id;
    private Long auditId;
    private Long itemId;
    private Long lotId;
    private String itemCode;
    private String lotCode;
    private Double auditQuantity;
    private Double available;
    private String reason;
    private String state;
    private String unit;
    private Double unitCost;
    private String createBy;
    private Date createDate;
    private String updateBy;
    private Date modifiedDate;
    private Integer status;
    
    /**
     * Tạo InvAuditDetailResponse từ InvAuditDetail entity
     */
    public static InvAuditDetailResponse of(com.xdp.inv.model.InvAuditDetail detail) {
        return InvAuditDetailResponse.builder()
                .id(detail.getId())
                .auditId(detail.getAuditId())
                .itemId(detail.getItemId())
                .lotId(detail.getLotId())
                .itemCode(detail.getItemCode())
                .lotCode(detail.getLotCode())
                .auditQuantity(detail.getAuditQuantity())
                .available(detail.getAvailable())
                .reason(detail.getReason())
                .state(detail.getState())
                .unit(detail.getUnit())
                .unitCost(detail.getUnitCost())
                .createBy(detail.getCreateBy())
                .createDate(detail.getCreateDate())
                .updateBy(detail.getUpdateBy())
                .modifiedDate(detail.getModifiedDate())
                .status(detail.getStatus())
                .build();
    }
}
