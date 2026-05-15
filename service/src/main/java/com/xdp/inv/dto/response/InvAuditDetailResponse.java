package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

/**
 * Response DTO cho InvAuditDetail
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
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

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant createDate;

    private String updateBy;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant modifiedDate;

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
