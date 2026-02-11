package com.xdp.scm_inv.sdk.dto.search;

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
public class ItemWarehouseSearch extends BasicSearch {

    @Builder.Default
    String itemCode = DEFAULT_STRING;

    @Builder.Default
    Set<Long> siteIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<Long> warehouseIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<Long> locationIds = DEFAULT_LONG_SET;

    @Builder.Default
    Set<Long> itemIds = DEFAULT_LONG_SET;

    public void setItemCode(String itemCode) {
        this.itemCode = ObjectUtils.isEmpty(itemCode) ? BasicSearch.DEFAULT_STRING : itemCode;
    }

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? BasicSearch.DEFAULT_LONG_SET : siteIds;
    }

    public void setWarehouseIds(Set<Long> warehouseIds) {
        this.warehouseIds = ObjectUtils.isEmpty(warehouseIds) ? BasicSearch.DEFAULT_LONG_SET : warehouseIds;
    }

    public void setLocationIds(Set<Long> locationIds) {
        this.locationIds = ObjectUtils.isEmpty(locationIds) ? BasicSearch.DEFAULT_LONG_SET : locationIds;
    }

    public void setItemIds(Set<Long> itemIds) {
        this.itemIds = ObjectUtils.isEmpty(itemIds) ? BasicSearch.DEFAULT_LONG_SET : itemIds;
    }

}
