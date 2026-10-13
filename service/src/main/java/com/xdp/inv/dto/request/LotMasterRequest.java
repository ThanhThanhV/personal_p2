package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Request DTO cho LotMaster
 */
@Schema(name = "LotMasterRequest", description = "Dữ liệu nguồn dùng để tạo lô từ giao dịch kho")
public interface LotMasterRequest {

    // Từ ItemTransaction
    @Schema(description = "Định danh dòng giao dịch kho", example = "1000000000001")
    Long getId();

    @Schema(description = "Mã dòng giao dịch", example = "LINE-001")
    String getCode();

    @Schema(description = "Định danh chứng từ kho", example = "1000000000101")
    Long getInvHeaderId();

    @Schema(description = "Mã chứng từ kho", example = "GR-20260918-001")
    String getTransCode();

    @Schema(description = "Loại lô", example = "AUTO")
    String getType();

    @Schema(description = "Định danh hàng hóa", example = "1000000000201")
    Long getItemId();

    @Schema(description = "Mã hàng hóa", example = "PHONE-001")
    String getItemCode();

    // Long getToSiteId();
    // Long getToWarehouseId();
    // Long getFromSiteId();
    // Long getFromWarehouseId();

    @Schema(description = "Định danh nhà máy", example = "1000000000301")
    Long getSiteId();

    @Schema(description = "Mã nhà máy", example = "SITE-HN")
    String getSiteCode();

    @Schema(description = "Định danh kho", example = "1000000000401")
    Long getWarehouseId();

    @Schema(description = "Mã kho", example = "WH-HN-01")
    String getWarehouseCode();

    @Schema(description = "Định danh vị trí kho", example = "1000000000501", nullable = true)
    Long getLocationId();

    @Schema(description = "Mã vị trí kho", example = "A01-R01-B01", nullable = true)
    String getLocationCode();

    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    String getLocationType();

    @Schema(description = "Số lượng giao dịch", example = "100.000000")
    BigDecimal getQuantity();

    @Schema(description = "Đơn vị giao dịch", example = "THUNG")
    String getUnit();

    @Schema(description = "Đơn vị cơ sở", example = "CAI")
    String getBaseUnit();

    @Schema(description = "Đơn giá", example = "125000.000000")
    BigDecimal getCost();

    @Schema(description = "Tổng giá trị", example = "12500000.000000")
    BigDecimal getTotalAmount();

    @Schema(description = "Mô tả dòng giao dịch", example = "Nhập điện thoại đợt 1", nullable = true)
    String getDescription();

    @Schema(description = "Trạng thái nghiệp vụ", example = "APPROVED")
    String getState();

    // Từ Item
    @Schema(description = "Tên hàng hóa", example = "Điện thoại mẫu A")
    String getItemName();

    @Schema(description = "Mô tả hàng hóa", example = "Điện thoại có quản lý serial", nullable = true)
    String getItemDescription();

    @Schema(description = "Số ngày lưu kho", example = "365")
    Integer getShelfLife();

    @Schema(description = "Đơn vị cơ sở của hàng hóa", example = "CAI")
    String getItemUnit();

    // Từ InvHeader (nếu cần)
    @Schema(description = "Thời điểm giao dịch", example = "2026-09-18T08:30:00Z")
    Instant getTransDate();

    @Schema(description = "Ngày sản xuất của lô", nullable = true)
    Instant getManufacturedAt();

    @Schema(description = "Thời điểm hết hạn loại trừ của lô", nullable = true)
    Instant getExpiredAt();

    @Schema(description = "Số hóa đơn", example = "INV-20260918-001", nullable = true)
    String getInvoiceNo();

    @Schema(description = "Mã chứng từ kho", example = "GR-20260918-001")
    String getInvHeaderCode();
}
