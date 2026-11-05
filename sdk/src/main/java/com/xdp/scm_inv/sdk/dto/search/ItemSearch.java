package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.condition.ConditionTreeDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Set;

@EqualsAndHashCode(callSuper = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class ItemSearch extends BasicSearch {

    @Builder.Default
    @Schema(description = "ID goods loại")
    Long goodsTypeId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "ID goods nhóm")
    Long goodsGroupId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "ID goods origin")
    Long goodsOriginId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "ID goods property")
    Long goodsPropertyId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "ID tài khoản")
    String accountId = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Goods loại ids")
    Set<Long> goodsTypeIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Goods nhóm ids")
    Set<Long> goodsGroupIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Goods origin ids")
    Set<Long> goodsOriginIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Goods property ids")
    Set<Long> goodsPropertyIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Pricing methods")
    Set<String> pricingMethods = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Tài khoản ids")
    Set<String> accountIds = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Units")
    Set<String> units = DEFAULT_STRING_SET;

    @Schema(description = "Conditions")
    ConditionTreeDTO conditions;

    public Set<Long> getGoodsTypeIds() {
        return ObjectUtils.isEmpty(goodsTypeIds) ? DEFAULT_LONG_SET : goodsTypeIds;
    }

    public Set<Long> getGoodsGroupIds() {
        return ObjectUtils.isEmpty(goodsGroupIds) ? DEFAULT_LONG_SET : goodsGroupIds;
    }

    public Set<Long> getGoodsOriginIds() {
        return ObjectUtils.isEmpty(goodsOriginIds) ? DEFAULT_LONG_SET : goodsOriginIds;
    }

    public Set<Long> getGoodsPropertyIds() {
        return ObjectUtils.isEmpty(goodsPropertyIds) ? DEFAULT_LONG_SET : goodsPropertyIds;
    }

    public Set<String> getPricingMethods() {
        return ObjectUtils.isEmpty(pricingMethods) ? DEFAULT_STRING_SET : pricingMethods;
    }

    public Set<String> getAccountIds() {
        return ObjectUtils.isEmpty(accountIds) ? DEFAULT_STRING_SET : accountIds;
    }

    public Set<String> getUnits() {
        return ObjectUtils.isEmpty(units) ? DEFAULT_STRING_SET : units;
    }

}
