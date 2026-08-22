package com.xdp.scm_inv.sdk.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * SL 1 NVL/thanh pham da xuat ban (GI-SO) trong 1 ky, da gom (SUM) san theo item - dung cho cum
 * Gia thanh mrp-service (B11a - dieu chinh hoi to 632/155 khi mo khoa tinh lai ky da "Da tinh").
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class SoldQuantityLineDTO {
    private Long itemId;
    private String itemCode;
    private BigDecimal quantitySold;
}
