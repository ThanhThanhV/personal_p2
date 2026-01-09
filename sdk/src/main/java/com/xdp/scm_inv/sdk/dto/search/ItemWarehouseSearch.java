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

    Set<Long> siteIds;

    Set<Long> warehouseIds;

    Set<Long> itemIds;

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? BasicSearch.DEFAULT_LONG_SET : siteIds;
    }

    public void setWarehouseIds(Set<Long> warehouseIds) {
        this.warehouseIds = ObjectUtils.isEmpty(warehouseIds) ? BasicSearch.DEFAULT_LONG_SET : warehouseIds;
    }

    public void setItemIds(Set<Long> itemIds) {
        this.itemIds = ObjectUtils.isEmpty(itemIds) ? BasicSearch.DEFAULT_LONG_SET : itemIds;
    }

}
