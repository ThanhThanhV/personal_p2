package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.SuperBuilder;

@EqualsAndHashCode(callSuper = true)
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class ItemSearch extends BasicSearch {
    @Builder.Default
    private Long goodsTypeId = -1L;
    @Builder.Default
    private Long goodsGroupId = -1L;
    @Builder.Default
    private Long goodsOriginId = -1L;
    @Builder.Default
    private Long goodsPropertyId = -1L;
    @Builder.Default
    private String pricingMethod = "#";
    @Builder.Default
    private String accountId = "#";
    @Builder.Default
    private String unit = "#";

}
