package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputItemsResponse {
    @Schema(description = "ID vật tư / hàng hóa")
    private String itemId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    @Schema(description = "Sl ton dau")
    private BigDecimal slTonDau;
    @Schema(description = "Gt ton dau")
    private BigDecimal gtTonDau;
    @Schema(description = "Sl nhap tk")
    private BigDecimal slNhapTk;
    @Schema(description = "Gt nhap tk")
    private BigDecimal gtNhapTk;
    @Schema(description = "Sl xuat tk")
    private BigDecimal slXuatTk;
    @Schema(description = "Gt xuat tk")
    private BigDecimal gtXuatTk;
    @Schema(description = "Sl ton cuoi")
    private BigDecimal slTonCuoi;
    @Schema(description = "Gt ton cuoi")
    private BigDecimal gtTonCuoi;
}
