package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * Interface cho thống kê lot theo warehouse
 */
@Schema(name = "LotWarehouseStatistic", description = "Thống kê tồn lô theo hàng hóa, kho và vị trí")
public interface LotWarehouseStatistic {
    @Schema(description = "Định danh hàng hóa", example = "1000000000001")
    Long getItemId();

    @Schema(description = "Phương pháp tính giá", example = "FIFO")
    String getPricingMethod();

    @Schema(description = "Đơn vị tính", example = "CAI")
    String getUnit();

    @Schema(description = "Loại lô", example = "AUTO")
    String getType();

    @Schema(description = "Giá trị mã hàng hóa từ projection", example = "10001")
    Long getItemCode();

    @Schema(description = "Định danh nhà máy", example = "1000000000101")
    Long getSiteId();

    @Schema(description = "Định danh kho", example = "1000000000201")
    Long getWarehouseId();

    @Schema(description = "Định danh vị trí kho", example = "1000000000301", nullable = true)
    Long getLocationId();

    @Schema(description = "Đường dẫn vị trí kho", example = "ZONE-A/A01/R01/B01", nullable = true)
    String getLocationPath();

    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    String getLocationType();

    @Schema(description = "Số lượng còn khả dụng", example = "80.000000")
    BigDecimal getAvailable();

    @Schema(description = "Loại giao dịch", example = "GR")
    String getTransType();

    @Schema(description = "Đơn giá của lô", example = "125000.000000")
    BigDecimal getUnitCost();
}
