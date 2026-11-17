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

    @Schema(description = "itemName; metadata danh mục lấy theo batch từ MD")
    String itemName;

    @Schema(description = "minOnHand; metadata danh mục lấy theo batch từ MD")
    Integer minOnHand;

    @Schema(description = "maxOnHand; metadata danh mục lấy theo batch từ MD")
    Integer maxOnHand;

    @Schema(description = "auditCode; metadata danh mục lấy theo batch từ MD")
    String auditCode;

    @Schema(description = "siteId; metadata danh mục lấy theo batch từ MD")
    Long siteId;

    @Schema(description = "siteCode; metadata danh mục lấy theo batch từ MD")
    String siteCode;

    @Schema(description = "siteName; metadata danh mục lấy theo batch từ MD")
    String siteName;

    @Schema(description = "warehouseId; metadata danh mục lấy theo batch từ MD")
    Long warehouseId;

    @Schema(description = "warehouseCode; metadata danh mục lấy theo batch từ MD")
    String warehouseCode;

    @Schema(description = "warehouseName; metadata danh mục lấy theo batch từ MD")
    String warehouseName;

    @Schema(description = "locationId; metadata danh mục lấy theo batch từ MD")
    Long locationId;

    @Schema(description = "locationCode; metadata danh mục lấy theo batch từ MD")
    String locationCode;

    @Schema(description = "locationName; metadata danh mục lấy theo batch từ MD")
    String locationName;

    @Schema(description = "discrepancy; metadata danh mục lấy theo batch từ MD")
    BigDecimal discrepancy;

    @Schema(description = "totalAmount; metadata danh mục lấy theo batch từ MD")
    BigDecimal totalAmount;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public InvAuditDetailResponse(
            Long id, Long auditId, Long itemId, Long lotId, String lotCode, BigDecimal auditQuantity,
            BigDecimal available, String reason, String state, String unit, BigDecimal unitCost, String createBy,
            Instant createDate, String updateBy, Instant modifiedDate, Integer status, String auditCode,
            Long siteId, Long warehouseId, Long locationId, BigDecimal discrepancy, BigDecimal totalAmount) {
        this.id = id;
        this.auditId = auditId;
        this.itemId = itemId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.auditQuantity = auditQuantity;
        this.available = available;
        this.reason = reason;
        this.state = state;
        this.unit = unit;
        this.unitCost = unitCost;
        this.createBy = createBy;
        this.createDate = createDate;
        this.updateBy = updateBy;
        this.modifiedDate = modifiedDate;
        this.status = status;
        this.auditCode = auditCode;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.discrepancy = discrepancy;
        this.totalAmount = totalAmount;
    }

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
