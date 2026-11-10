package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Request DTO cho LotMaster
 */
@Schema(name = "LotMasterRequest", description = "Dữ liệu nguồn dùng để tạo lô từ giao dịch kho")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LotMasterRequest {

    @Schema(description = "Trạng thái Item MD dùng để kiểm tra nội bộ", hidden = true)
    @JsonIgnore
    private Integer catalogItemStatus;

    // Từ ItemTransaction
    @Schema(description = "Định danh dòng giao dịch kho", example = "1000000000001")
    private Long id;

    @Schema(description = "Mã dòng giao dịch", example = "LINE-001")
    private String code;

    @Schema(description = "Định danh chứng từ kho", example = "1000000000101")
    private Long invHeaderId;

    @Schema(description = "Mã chứng từ kho", example = "GR-20260918-001")
    private String transCode;

    @Schema(description = "Loại lô", example = "AUTO")
    private String type;

    @Schema(description = "Định danh hàng hóa", example = "1000000000201")
    private Long itemId;

    @Schema(description = "Mã hàng hóa", example = "PHONE-001")
    private String itemCode;

    // Long getToSiteId();
    // Long getToWarehouseId();
    // Long getFromSiteId();
    // Long getFromWarehouseId();

    @Schema(description = "Định danh nhà máy", example = "1000000000301")
    private Long siteId;

    @Schema(description = "Mã nhà máy", example = "SITE-HN")
    private String siteCode;

    @Schema(description = "Định danh kho", example = "1000000000401")
    private Long warehouseId;

    @Schema(description = "Mã kho", example = "WH-HN-01")
    private String warehouseCode;

    @Schema(description = "Định danh vị trí kho", example = "1000000000501", nullable = true)
    private Long locationId;

    @Schema(description = "Mã vị trí kho", example = "A01-R01-B01", nullable = true)
    private String locationCode;

    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    private String locationType;

    @Schema(description = "Số lượng giao dịch", example = "100.000000")
    private BigDecimal quantity;

    @Schema(description = "Đơn vị giao dịch", example = "THUNG")
    private String unit;

    @Schema(description = "Đơn vị cơ sở", example = "CAI")
    private String baseUnit;

    @Schema(description = "Đơn giá", example = "125000.000000")
    private BigDecimal cost;

    @Schema(description = "Tổng giá trị", example = "12500000.000000")
    private BigDecimal totalAmount;

    @Schema(description = "Mô tả dòng giao dịch", example = "Nhập điện thoại đợt 1", nullable = true)
    private String description;

    @Schema(description = "Trạng thái nghiệp vụ", example = "APPROVED")
    private String state;

    // Từ Item
    @Schema(description = "Tên hàng hóa", example = "Điện thoại mẫu A")
    private String itemName;

    @Schema(description = "Mô tả hàng hóa", example = "Điện thoại có quản lý serial", nullable = true)
    private String itemDescription;

    @Schema(description = "Số ngày lưu kho", example = "365")
    private Integer shelfLife;

    @Schema(description = "Đơn vị cơ sở của hàng hóa", example = "CAI")
    private String itemUnit;

    // Từ InvHeader (nếu cần)
    @Schema(description = "Thời điểm giao dịch", example = "2026-09-18T08:30:00Z")
    private Instant transDate;

    @Schema(description = "Ngày sản xuất của lô", nullable = true)
    private Instant manufacturedAt;

    @Schema(description = "Thời điểm hết hạn loại trừ của lô", nullable = true)
    private Instant expiredAt;

    @Schema(description = "Số hóa đơn", example = "INV-20260918-001", nullable = true)
    private String invoiceNo;

    @Schema(description = "Mã chứng từ kho", example = "GR-20260918-001")
    private String invHeaderCode;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotMasterRequest(
            Long id, String code, Long invHeaderId, String transCode, String type, Long itemId, Long siteId,
            Long warehouseId, Long locationId, String locationType, BigDecimal quantity, String unit,
            String baseUnit, BigDecimal cost, BigDecimal totalAmount, String description, String state,
            Instant transDate, Instant manufacturedAt, Instant expiredAt, String invoiceNo, String invHeaderCode) {
        this.id = id;
        this.code = code;
        this.invHeaderId = invHeaderId;
        this.transCode = transCode;
        this.type = type;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.quantity = quantity;
        this.unit = unit;
        this.baseUnit = baseUnit;
        this.cost = cost;
        this.totalAmount = totalAmount;
        this.description = description;
        this.state = state;
        this.transDate = transDate;
        this.manufacturedAt = manufacturedAt;
        this.expiredAt = expiredAt;
        this.invoiceNo = invoiceNo;
        this.invHeaderCode = invHeaderCode;
    }
}
