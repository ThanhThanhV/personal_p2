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

    @Test
    void rejectsNonPositiveQuantityForIssueAndTransfer() {
        LotTransactionDTO zeroQtyGi = row(10L, 20L, 30L);
        zeroQtyGi.setAction("GI");
        zeroQtyGi.setQuantity(BigDecimal.ZERO);

        LotTransactionDTO zeroQtyTransfer = row(10L, 20L, 30L);
        zeroQtyTransfer.setAction("TRANSFER");
        zeroQtyTransfer.setQuantity(BigDecimal.ZERO);

        LotTransactionDTO zeroQtyDefault = row(10L, 20L, 30L);
        zeroQtyDefault.setQuantity(BigDecimal.ZERO);

        LotTransactionDTO negativeQty = row(10L, 20L, 30L);
        negativeQty.setQuantity(new BigDecimal("-1.5"));

        LotTransactionDTO positiveQty = row(10L, 20L, 30L);
        positiveQty.setAction("GI");
        positiveQty.setQuantity(new BigDecimal("1.5"));

        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(zeroQtyGi)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(zeroQtyTransfer)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(zeroQtyDefault)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(negativeQty)))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(positiveQty)))
                .doesNotThrowAnyException();
    }

    @Test
    void allowsZeroQuantityForAdjustment() {
        LotTransactionDTO adjInZeroQty = row(10L, 20L, 30L);
        adjInZeroQty.setAction("ADJ-IN");
        adjInZeroQty.setQuantity(BigDecimal.ZERO);

        LotTransactionDTO adjOutZeroQty = row(10L, 20L, 30L);
        adjOutZeroQty.setAction("ADJ-OUT");
        adjOutZeroQty.setQuantity(BigDecimal.ZERO);

        LotTransactionDTO auditZeroQty = row(10L, 20L, 30L);
        auditZeroQty.setRefType("AUDIT");
        auditZeroQty.setQuantity(BigDecimal.ZERO);

        LotTransactionDTO diffAmountZeroQty = row(10L, 20L, 30L);
        diffAmountZeroQty.setAdjustDiffAmount(new BigDecimal("50000"));
        diffAmountZeroQty.setQuantity(BigDecimal.ZERO);

        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(adjInZeroQty)))
                .doesNotThrowAnyException();
        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(adjOutZeroQty)))
                .doesNotThrowAnyException();
        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(auditZeroQty)))
                .doesNotThrowAnyException();
        assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(diffAmountZeroQty)))
                .doesNotThrowAnyException();
    }

    @Test
    void issueAndTransferCannotUseAdjustmentMetadataToAllowZero() {
        for (String action : List.of("GI", "GI-SO", "TRANSFER", "INV-TRN", "GI-ADJUST", "REVALUATION")) {
            LotTransactionDTO movement = row(10L, 20L, 30L);
            movement.setAction(action);
            movement.setQuantity(BigDecimal.ZERO);
            movement.setAdjustDiffAmount(BigDecimal.ZERO);
            movement.setRefType("AUDIT");
            movement.setTransCode("ADJ-IN");

            assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(movement)))
                    .as(action)
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void arbitraryTransactionCodeDoesNotIdentifyAnAdjustment() {
        LotTransactionDTO movement = row(10L, 20L, 30L);
        movement.setTransCode("GI-ADJUST-01");
        movement.setQuantity(BigDecimal.ZERO);

        assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(movement)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void adjustmentsKeepZeroValueMovementsButRejectNegativeQuantity() {
        for (String action : List.of("ADJ-IN", "ADJ-OUT", "ADJ", "ADJUSTMENT")) {
            LotTransactionDTO movement = row(10L, 20L, 30L);
            movement.setAction(action);
            movement.setQuantity(new BigDecimal("0.000000"));
            movement.setTotalAmount(new BigDecimal("50000"));
            assertThatCode(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(movement)))
                    .as(action)
                    .doesNotThrowAnyException();

            movement.setQuantity(new BigDecimal("-0.000001"));
            assertThatThrownBy(() -> LotTransactionCustomRepo.validateRequiredReferences(List.of(movement)))
                    .as(action)
                    .isInstanceOf(BusinessException.class);
        }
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
