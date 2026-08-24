package com.xdp.inv.model;

import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LotTransactionRequiredReferencesTest {

    @Test
    void acceptsResolvedInventoryDimensions() {
        LotTransaction row = row(10L, 20L, 30L);

        assertThatCode(row::validateRequiredReferences).doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingDimensionsForJpaWriters() {
        assertThatThrownBy(() -> row(null, 20L, 30L).validateRequiredReferences())
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> row(10L, null, 30L).validateRequiredReferences())
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> row(10L, 20L, null).validateRequiredReferences())
                .isInstanceOf(BusinessException.class);
    }

    private LotTransaction row(Long itemId, Long siteId, Long warehouseId) {
        return LotTransaction.builder()
                .id(1L)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .build();
    }
}
