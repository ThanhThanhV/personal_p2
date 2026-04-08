package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputItemsResponse {
    private String itemId;
    private String itemCode;
    private String itemName;
    private String unit;
    private BigDecimal slTonDau;
    private BigDecimal gtTonDau;
    private BigDecimal slNhapTk;
    private BigDecimal gtNhapTk;
    private BigDecimal slXuatTk;
    private BigDecimal gtXuatTk;
    private BigDecimal slTonCuoi;
    private BigDecimal gtTonCuoi;
}
