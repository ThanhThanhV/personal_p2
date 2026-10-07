package com.xdp.inv.report.inventory_movement_site.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kết quả báo cáo xuất nhập tồn theo site")
public class InventoryMovementSiteResponse {

    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;

    @Schema(description = "Đơn vị tính")
    private String unitName;

    @Schema(description = "Nhóm hàng hóa")
    private String itemGroup;

    @Schema(description = "Loại hàng hóa")
    private String itemType;

    @Schema(description = "Mã site (nhà máy / chi nhánh)")
    private String siteCode;

    @Schema(description = "Tên site (nhà máy / chi nhánh)")
    private String siteName;

    @Schema(description = "Số lượng tồn đầu kỳ")
    private BigDecimal slTonDau;

    @Schema(description = "Giá trị tồn đầu kỳ")
    private BigDecimal gtTonDau;

    @Schema(description = "Số lượng nhập trong kỳ")
    private BigDecimal slNhapTk;

    @Schema(description = "Giá trị nhập trong kỳ")
    private BigDecimal gtNhapTk;

    @Schema(description = "Số lượng xuất trong kỳ")
    private BigDecimal slXuatTk;

    @Schema(description = "Giá trị xuất trong kỳ")
    private BigDecimal gtXuatTk;

    @Schema(description = "Số lượng tồn cuối kỳ")
    private BigDecimal slTonCuoi;

    @Schema(description = "Giá trị tồn cuối kỳ")
    private BigDecimal gtTonCuoi;
}
