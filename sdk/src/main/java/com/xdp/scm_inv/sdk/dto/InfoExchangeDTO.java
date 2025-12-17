package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Ty le quy doi
public class InfoExchangeDTO {

    Long itemId;

    Long warehouseId;

    Long siteId;

    String unit;

    double available;

    double totalQuantity;

    Double rate;

    boolean isBase;

}
