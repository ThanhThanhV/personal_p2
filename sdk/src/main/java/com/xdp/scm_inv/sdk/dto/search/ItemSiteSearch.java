package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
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
public class ItemSiteSearch extends BasicSearch {

    @Builder.Default
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Nhà máy ids")
    Set<Long> siteIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Vật tư/hàng hóa ids")
    Set<Long> itemIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Nhóm hàng hóa ids")
    Set<Long> goodsGroupIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Loại hàng hóa ids")
    Set<Long> goodsTypeIds = DEFAULT_LONG_SET;

    public void setItemCode(String itemCode) {
        this.itemCode = ObjectUtils.isEmpty(itemCode) ? BasicSearch.DEFAULT_STRING : itemCode;
    }

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? BasicSearch.DEFAULT_LONG_SET : siteIds;
    }

    public void setItemIds(Set<Long> itemIds) {
        this.itemIds = ObjectUtils.isEmpty(itemIds) ? BasicSearch.DEFAULT_LONG_SET : itemIds;
    }

    public void setGoodsGroupIds(Set<Long> goodsGroupIds) {
        this.goodsGroupIds = ObjectUtils.isEmpty(goodsGroupIds) ? BasicSearch.DEFAULT_LONG_SET : goodsGroupIds;
    }

    public void setGoodsTypeIds(Set<Long> goodsTypeIds) {
        this.goodsTypeIds = ObjectUtils.isEmpty(goodsTypeIds) ? BasicSearch.DEFAULT_LONG_SET : goodsTypeIds;
    }
}
