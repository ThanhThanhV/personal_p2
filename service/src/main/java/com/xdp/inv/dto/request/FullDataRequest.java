package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Shared with inventory-report-by-site; keep when removing deprecated report components.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FullDataRequest {
    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;
    @Schema(description = "Vật tư/hàng hóa nhóm")
    private String itemGroup;
    @Schema(description = "Vật tư/hàng hóa loại")
    private String itemType;
    @Schema(description = "Unit tên")
    private String unitName;
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;
    @Schema(description = "Nhà máy tên")
    private String siteName;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "Mã kho hàng")
    private String warehouseCode;
    @Schema(description = "Kho tên")
    private String warehouseName;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;

    @Builder.Default
    @Schema(description = "Sl ton dau")
    private BigDecimal slTonDau = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Gt ton dau")
    private BigDecimal gtTonDau = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Sl nhap tk")
    private BigDecimal slNhapTk = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Gt nhap tk")
    private BigDecimal gtNhapTk = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Sl xuat tk")
    private BigDecimal slXuatTk = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Gt xuat tk")
    private BigDecimal gtXuatTk = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Sl ton cuoi")
    private BigDecimal slTonCuoi = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Gt ton cuoi")
    private BigDecimal gtTonCuoi = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled = false;
}
