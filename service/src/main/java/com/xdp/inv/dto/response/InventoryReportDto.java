package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
@Data
@AllArgsConstructor
@NoArgsConstructor
public class InventoryReportDto {
    private String siteName;
    private String warehouse;
    private String zone;
    private String rack;
    private String cell;
    private String itemCode;
    private String itemName;
    private String unitName;
    private String period;          // yyyy-MM
    private BigDecimal slTonDau;
    private BigDecimal slNhapTk;
    private BigDecimal slXuatTk;
    private BigDecimal slTonCuoi;
}
