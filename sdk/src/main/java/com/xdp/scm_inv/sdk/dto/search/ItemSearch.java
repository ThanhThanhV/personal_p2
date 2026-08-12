package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(description = "Keyword")
    String keyword = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;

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
    @Schema(description = "Đơn vị tính giao dịch")
    String unit = DEFAULT_STRING;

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

    @Builder.Default
    @Schema(description = "Vật tư/hàng hóa ids")
    Set<Long> itemIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Vật tư/hàng hóa codes")
    Set<String> itemCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Nhà máy codes")
    Set<String> siteCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Kho codes")
    Set<String> warehouseCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "ID nhà máy")
    Long siteId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "ID kho")
    Long warehouseId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "ID location")
    Long locationId = DEFAULT_LONG;

    @Schema(description = "Conditions")
    ConditionTreeDTO conditions;

}
