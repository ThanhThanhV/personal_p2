package com.xdp.scm_inv.sdk.dto.search;

import com.xdp.scm_inv.sdk.dto.condition.ConditionTreeDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Set;

@EqualsAndHashCode(callSuper = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSearch extends BasicSearch {

    @Builder.Default
    String keyword = DEFAULT_STRING;

    @Builder.Default
    Integer status = DEFAULT_INT;

    @Builder.Default
    Long goodsTypeId = DEFAULT_LONG;

    @Builder.Default
    Long goodsGroupId = DEFAULT_LONG;

    @Builder.Default
    Long goodsOriginId = DEFAULT_LONG;

    @Builder.Default
    Long goodsPropertyId = DEFAULT_LONG;

    @Builder.Default
    String pricingMethod = DEFAULT_STRING;

    @Builder.Default
    String accountId = DEFAULT_STRING;

    @Builder.Default
    String unit = DEFAULT_STRING;

    @Builder.Default
    Set<Long> goodsTypeIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<Long> goodsGroupIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<Long> goodsOriginIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<Long> goodsPropertyIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<String> pricingMethods = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> accountIds = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> units = DEFAULT_STRING_SET;

    @Builder.Default
    Set<Long> itemIds = DEFAULT_LONG_SET;

    ConditionTreeDTO conditions;

}
