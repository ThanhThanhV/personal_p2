package com.xdp.inv.report.inventory_movement_site.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kết quả báo cáo tổng hợp xuất nhập tồn (gộp tất cả site)")
public class InventoryMovementSummaryResponse {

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

    @Schema(description = "Số lượng tồn đầu kỳ (tổng tất cả site)")
    private BigDecimal slTonDau;

    @Schema(description = "Giá trị tồn đầu kỳ (tổng tất cả site)")
    private BigDecimal gtTonDau;

    @Schema(description = "Số lượng nhập trong kỳ (tổng tất cả site)")
    private BigDecimal slNhapTk;

    @Schema(description = "Giá trị nhập trong kỳ (tổng tất cả site)")
    private BigDecimal gtNhapTk;

    @Schema(description = "Số lượng xuất trong kỳ (tổng tất cả site)")
    private BigDecimal slXuatTk;

    @Schema(description = "Giá trị xuất trong kỳ (tổng tất cả site)")
    private BigDecimal gtXuatTk;

    @Schema(description = "Số lượng tồn cuối kỳ (tổng tất cả site)")
    private BigDecimal slTonCuoi;

    @Schema(description = "Giá trị tồn cuối kỳ (tổng tất cả site)")
    private BigDecimal gtTonCuoi;
}
