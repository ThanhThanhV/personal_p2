package com.xdp.inv.dto.search;

import com.xdp.inv.dto.request.AttributeConditionRequest;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;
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
    String keyword = "#";

    @Builder.Default
    Integer status = -1;

    @Builder.Default
    Long goodsTypeId = -1L;

    @Builder.Default
    Long goodsGroupId = -1L;

    @Builder.Default
    Long goodsOriginId = -1L;

    @Builder.Default
    Long goodsPropertyId = -1L;

    @Builder.Default
    String pricingMethod = "#";

    @Builder.Default
    String accountId = "#";

    @Builder.Default
    String unit = "#";

    @Builder.Default
    Set<Long> goodsTypeIds = Set.of(-1L);

    @Builder.Default
    Set<Long> goodsGroupIds = Set.of(-1L);

    @Builder.Default
    Set<Long> goodsOriginIds = Set.of(-1L);

    @Builder.Default
    Set<Long> goodsPropertyIds = Set.of(-1L);

    @Builder.Default
    Set<String> pricingMethods = Set.of("#");

    @Builder.Default
    Set<String> accountIds = Set.of("#");

    @Builder.Default
    Set<String> units = Set.of("#");

    @Builder.Default
    List<AttributeConditionRequest> conditions = new ArrayList<>();

}
