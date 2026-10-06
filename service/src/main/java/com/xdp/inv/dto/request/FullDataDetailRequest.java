package com.xdp.inv.dto.request;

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
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class FullDataDetailRequest {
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
    @Schema(description = "Nhà máy tên")
    private String siteName;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "Kho tên")
    private String warehouseName;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;

    @Builder.Default
    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled = false;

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
    @Schema(description = "Sl dc tang tk")
    private BigDecimal slDcTangTk;
    @Schema(description = "Gt dc tang tk")
    private BigDecimal gtDcTangTk;
    @Schema(description = "Sl dc giam tk")
    private BigDecimal slDcGiamTk;
    @Schema(description = "Gt dc giam tk")
    private BigDecimal gtDcGiamTk;
    @Schema(description = "Sl dc tu tk")
    private BigDecimal slDcTuTk;
    @Schema(description = "Gt dc tu tk")
    private BigDecimal gtDcTuTk;
    @Schema(description = "Sl dc den tk")
    private BigDecimal slDcDenTk;
    @Schema(description = "Gt dc den tk")
    private BigDecimal gtDcDenTk;
    @Schema(description = "Sl tach giam tk")
    private BigDecimal slTachGiamTk;
    @Schema(description = "Gt tach giam tk")
    private BigDecimal gtTachGiamTk;
    @Schema(description = "Sl tach tang tk")
    private BigDecimal slTachTangTk;
    @Schema(description = "Gt tach tang tk")
    private BigDecimal gtTachTangTk;
    @Schema(description = "Sl gop giam tk")
    private BigDecimal slGopGiamTk;
    @Schema(description = "Gt gop giam tk")
    private BigDecimal gtGopGiamTk;
    @Schema(description = "Sl gop tang tk")
    private BigDecimal slGopTangTk;
    @Schema(description = "Gt gop tang tk")
    private BigDecimal gtGopTangTk;

    @Schema(description = "Sl ton cuoi")
    private BigDecimal slTonCuoi;
    @Schema(description = "Gt ton cuoi")
    private BigDecimal gtTonCuoi;
}
