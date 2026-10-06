package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryClosingStockResponse {

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;
    @Schema(description = "Đơn vị tính")
    String unitName;
    String itemGroup;
    String itemType;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;
    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;
    @Schema(description = "Tên kho hàng")
    String warehouseName;

    @Schema(description = "Kỳ báo cáo (yyyy-MM)")
    String period;

    @Schema(description = "Số lượng tồn cuối kỳ")
    BigDecimal slTonCuoi;
    @Schema(description = "Giá trị tồn cuối kỳ (slTonCuoi × giá TB theo site)")
    BigDecimal gtTonCuoi;
    @Schema(description = "Giá trung bình theo site (averageCost từ item_site)")
    BigDecimal averageCost;
}
