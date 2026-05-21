package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseMonthlySummaryDTO {

    Long siteId;

    Long warehouseId;

    Long locationId;
    String locationType;

    Long itemId;

    String unit;

    @Builder.Default
    BigDecimal importQty = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal exportQty = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal importAmount = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal exportAmount = BigDecimal.ZERO;

}