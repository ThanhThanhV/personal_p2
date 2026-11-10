package com.xdp.inv.dto.projection;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/** Kết quả lỗi đầu tiên của native query kiểm cả batch chứng từ; không trả SQL/ID nội bộ cho người dùng. */
@Schema(hidden = true, description = "Projection nội bộ của repository; validator chuyển sang thông báo i18n")
public interface InventoryDocumentViolation {

    @Schema(description = "Nhóm lỗi nội bộ", allowableValues = {"DUPLICATE", "SOURCE", "STOCK"})
    String getReason();

    @Schema(description = "Mã phiếu hoặc nhóm phiếu cùng thiếu tồn trong batch")
    String getCode();

    @Schema(description = "Mã hàng hóa dùng hiển thị")
    String getItemCode();

    @Schema(description = "Tên hàng hóa dùng hiển thị")
    String getItemName();

    @Schema(description = "Đơn vị gốc cần đối soát")
    String getUnit();

    @Schema(description = "Tổng nhu cầu đã quy về đơn vị gốc")
    BigDecimal getRequired();

    @Schema(description = "Tồn khả dụng tại đúng cấp giá")
    BigDecimal getAvailable();

    Long getSiteId();

    Long getWarehouseId();

    Long getLocationId();

    @Schema(description = "Mã nhà máy; có thể trống với tồn giá cấp công ty")
    String getSiteCode();

    @Schema(description = "Mã kho của dòng bị trùng")
    String getWarehouseCode();

    @Schema(description = "Mã vị trí của dòng trùng; trống ở cấp kho")
    String getLocationCode();
}
