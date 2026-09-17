package com.xdp.inv.dto.search;

import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ItemSearchNormalizationTest {

    @Test
    void nullCommonFiltersUseBasicSearchSentinels() {
        ItemSearch search = new ItemSearch();
        search.setKeyword(null);
        search.setStatus(null);
        search.setIds(null);
        search.setItemIds(null);
        search.setItemCodes(null);
        search.setSiteIds(null);
        search.setSiteCodes(null);
        search.setWarehouseIds(null);
        search.setWarehouseCodes(null);
        search.setLocationIds(null);
        search.setLocationCodes(null);
        search.setItemTypes(null);
        search.setIgnoreItemTypes(null);
        search.setGoodsTypeIds(null);
        search.setGoodsGroupIds(null);
        search.setGoodsOriginIds(null);
        search.setGoodsPropertyIds(null);
        search.setPricingMethods(null);
        search.setAccountIds(null);
        search.setUnits(null);

        assertThat(search.getKeyword()).isEqualTo("#");
        assertThat(search.getStatus()).isEqualTo(-1);
        assertThat(search.getIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getItemIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getItemCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getSiteIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getSiteCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getWarehouseIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getWarehouseCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getLocationIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getLocationCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getItemTypes()).isEqualTo(Set.of("#"));
        assertThat(search.getIgnoreItemTypes()).isEqualTo(Set.of("#"));
        assertThat(search.getGoodsTypeIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getGoodsGroupIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getGoodsOriginIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getGoodsPropertyIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getPricingMethods()).isEqualTo(Set.of("#"));
        assertThat(search.getAccountIds()).isEqualTo(Set.of("#"));
        assertThat(search.getUnits()).isEqualTo(Set.of("#"));
    }

    @Test
    void itemSearchDoesNotShadowCommonBasicSearchFields() {
        assertThat(ItemSearch.class.getDeclaredFields())
                .extracting(java.lang.reflect.Field::getName)
                .doesNotContain(
                        "keyword", "status", "unit", "itemIds", "itemCodes",
                        "siteIds", "siteCodes", "warehouseIds", "warehouseCodes",
                        "locationIds", "locationCodes", "siteId", "warehouseId", "locationId"
                );
    }
}
