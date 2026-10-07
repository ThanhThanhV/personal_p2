package com.xdp.inv.repository.custom;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LotTransactionCustomRepoValidationTest {

    @Test
    void acceptsResolvedInventoryDimensions() {
        LotTransactionDTO row = row(10L, 20L, 30L);

        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(row)))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingItemSiteOrWarehouseBeforeJdbcBatch() {
        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(
                List.of(row(null, 20L, 30L))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(
                List.of(row(10L, null, 30L))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(
                List.of(row(10L, 20L, null))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void standardCostLayerRequiresPositiveSnapshotForNewRows() {
        LotTransactionDTO missing = row(10L, 20L, 30L);
        missing.setNew(true);
        missing.setPricingMethod("STANDARD_COST");

        LotTransactionDTO valid = row(10L, 20L, 30L);
        valid.setNew(true);
        valid.setPricingMethod("STANDARD_COST");
        valid.setStandardCost(new BigDecimal("80"));

        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(missing)))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(valid)))
                .doesNotThrowAnyException();
    }

    private LotTransactionDTO row(Long itemId, Long siteId, Long warehouseId) {
        return LotTransactionDTO.builder()
                .id(1L)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .build();
    }
}
