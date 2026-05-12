package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class FullDataDetailRequest {
    private Long itemId;
    private String itemCode;
    private String itemName;
    private String itemGroup;
    private String itemType;
    private String unitName;
    private Long siteId;
    private String siteName;
    private Long warehouseId;
    private String warehouseName;
    private String period;

    @Builder.Default
    private Boolean canceled = false;

    private BigDecimal slTonDau;
    private BigDecimal gtTonDau;

    private BigDecimal slNhapTk;
    private BigDecimal gtNhapTk;
    private BigDecimal slXuatTk;
    private BigDecimal gtXuatTk;
    private BigDecimal slDcTangTk;
    private BigDecimal gtDcTangTk;
    private BigDecimal slDcGiamTk;
    private BigDecimal gtDcGiamTk;
    private BigDecimal slDcTuTk;
    private BigDecimal gtDcTuTk;
    private BigDecimal slDcDenTk;
    private BigDecimal gtDcDenTk;
    private BigDecimal slTachGiamTk;
    private BigDecimal gtTachGiamTk;
    private BigDecimal slTachTangTk;
    private BigDecimal gtTachTangTk;
    private BigDecimal slGopGiamTk;
    private BigDecimal gtGopGiamTk;
    private BigDecimal slGopTangTk;
    private BigDecimal gtGopTangTk;

    private BigDecimal slTonCuoi;
    private BigDecimal gtTonCuoi;
}
