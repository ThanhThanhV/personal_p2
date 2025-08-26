package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotSplitItem {

    private String code;
    private Double quantity;
    private String unit;
    //percent, unit
    @Builder.Default
    private String type="UNIT"; // UNIT hoặc PERCENT
    private Double percentage;
}

