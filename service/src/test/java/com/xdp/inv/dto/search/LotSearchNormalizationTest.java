package com.xdp.inv.dto.search;

import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class LotSearchNormalizationTest {

    @Test
    void nullAndEmptyFiltersUseSafeQuerySentinels() {
        LotSearch search = LotSearch.builder()
                .status(null)
                .lotCodes(null)
                .siteCodes(null)
                .itemCodes(null)
                .locationCodes(null)
                .refHeaderCodes(null)
                .itemIds(null)
                .siteIds(null)
                .warehouseIds(null)
                .locationIds(null)
                .lotIds(null)
                .fromUnitCost(null)
                .toUnitCost(null)
                .build();

        assertThat(search.getStatus()).isEqualTo(-1);
        assertThat(search.getLotCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getSiteCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getItemCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getLocationCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getRefHeaderCodes()).isEqualTo(Set.of("#"));
        assertThat(search.getItemIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getSiteIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getWarehouseIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getLocationIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getLotIds()).isEqualTo(Set.of(-1L));
        assertThat(search.getFromUnitCost()).isEqualByComparingTo(BigDecimal.valueOf(-1));
        assertThat(search.getToUnitCost()).isEqualByComparingTo(BigDecimal.valueOf(-1));
    }
}
