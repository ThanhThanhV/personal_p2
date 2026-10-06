package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvRefUsageRequestDTO {
    private Long sourceLineId;
    private String sourceHeaderCode;
    @Builder.Default
    private String sourceType = "INV_GR";
    @Builder.Default
    private String targetType = "INVOICE_AP";
    private String targetHeaderCode;
    private Long targetLineId;
    private Long itemId;
    private String itemCode;
    private BigDecimal quantity;
}
