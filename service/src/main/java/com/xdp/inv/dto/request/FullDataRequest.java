package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FullDataRequest {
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
    private BigDecimal slTonDau = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal gtTonDau = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal slNhapTk = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal gtNhapTk = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal slXuatTk = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal gtXuatTk = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal slTonCuoi = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal gtTonCuoi = BigDecimal.ZERO;

    @Builder.Default
    private Boolean canceled = false;
}
