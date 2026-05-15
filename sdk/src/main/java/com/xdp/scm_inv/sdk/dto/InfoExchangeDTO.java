package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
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

    @Builder.Default
    double available = 0.0;

    @Builder.Default
    double totalQuantity = 0.0;

    Double rate;

    @Builder.Default
    @JsonProperty("isBase")
    boolean isBase = false;

}
