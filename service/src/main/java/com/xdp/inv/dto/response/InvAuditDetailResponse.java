package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID Kiểm kê")
    private Long auditId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemId;
    @Schema(description = "Mã lô hàng")
    private String lotId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Mã số lô hàng")
    private String lotCode;
    @Schema(description = "Kiểm kê số lượng")
    private Double auditQuantity;
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    private Double available;
    @Schema(description = "Reason")
    private String reason;
    @Schema(description = "Trạng thái xử lý")
    private String state;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    @Schema(description = "Đơn giá vốn vật tư")
    private Double unitCost;
    @Schema(description = "Người tạo bản ghi")
    private String createBy;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    @Schema(description = "Người cập nhật bản ghi")
    private String updateBy;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày cập nhật bản ghi")
    Instant modifiedDate;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;

    /**
     * Tạo InvAuditDetailResponse từ InvAuditDetail entity
     */
    public static InvAuditDetailResponse of(com.xdp.inv.model.InvAuditDetail detail) {
        return InvAuditDetailResponse.builder()
                .id(detail.getId())
                .auditId(detail.getAuditId())
                .itemId(detail.getItemCode())
                .lotId(detail.getLotCode())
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
