package com.xdp.inv.report.closing_stock.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kết quả báo cáo tồn cuối kỳ V2")
public class ClosingStockV2Response {

    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;

    @Schema(description = "Đơn vị tính")
    private String unitName;

    private String itemGroup;
    private String itemType;

    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

    @Schema(description = "Tên nhà máy / chi nhánh")
    private String siteName;

    @Schema(description = "Mã kho hàng")
    private String warehouseCode;

    @Schema(description = "Tên kho hàng")
    private String warehouseName;

    @Schema(description = "Số lượng tồn cuối kỳ")
    private BigDecimal slTonCuoi;

    @Schema(description = "Giá trị tồn cuối kỳ = slTonCuoi × averageCost từ item_site")
    private BigDecimal gtTonCuoi;

    @Schema(description = "Giá trung bình hiện tại theo site (từ item_site.averageCost)")
    private BigDecimal averageCost;
}
