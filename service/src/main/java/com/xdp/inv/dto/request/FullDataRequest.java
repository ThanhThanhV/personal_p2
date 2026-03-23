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
    private BigDecimal slTonDau = BigDecimal.ZERO;
    private BigDecimal gtTonDau = BigDecimal.ZERO;
    private BigDecimal slNhapTk = BigDecimal.ZERO;
    private BigDecimal gtNhapTk = BigDecimal.ZERO;
    private BigDecimal slXuatTk = BigDecimal.ZERO;
    private BigDecimal gtXuatTk = BigDecimal.ZERO;
    private BigDecimal slTonCuoi = BigDecimal.ZERO;
    private BigDecimal gtTonCuoi = BigDecimal.ZERO;
    private Boolean canceled = false;
}
