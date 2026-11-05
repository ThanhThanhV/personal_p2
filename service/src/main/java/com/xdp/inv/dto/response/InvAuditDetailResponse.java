package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.InvAuditDetail;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Response DTO cho InvAuditDetail
 */
@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
@Schema(description = "Ảnh chi tiết kiểm kê đã lưu. Lô không tạo thêm khóa dòng nếu hàng/site/kho/vị trí đã có; "
        + "số lượng/giá trị chênh lệch được xử lý theo luồng điều chỉnh kiểm kê riêng.")
public class InvAuditDetailResponse {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID Kiểm kê")
    Long auditId;

    @Schema(description = "ID hàng hóa nội bộ Kho")
    Long itemId;

    @Schema(description = "ID lô hàng nội bộ Kho")
    Long lotId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Mã số lô hàng")
    String lotCode;

    @Schema(description = "Kiểm kê số lượng")
    BigDecimal auditQuantity;

    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available;

    @Schema(description = "Lý do ghi nhận hoặc điều chỉnh số lượng")
    String reason;

    @Schema(description = "Trạng thái xử lý")
    String state;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    @Schema(description = "Người tạo bản ghi")
    String createBy;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    @Schema(description = "Người cập nhật bản ghi")
    String updateBy;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày cập nhật bản ghi")
    Instant modifiedDate;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    /**
     * Tạo InvAuditDetailResponse từ InvAuditDetail entity
     */
    public static InvAuditDetailResponse of(InvAuditDetail detail) {
        return InvAuditDetailResponse.builder()
                .id(detail.getId())
                .auditId(detail.getAuditId())
                .itemId(detail.getItemId())
                .lotId(detail.getLotId())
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
