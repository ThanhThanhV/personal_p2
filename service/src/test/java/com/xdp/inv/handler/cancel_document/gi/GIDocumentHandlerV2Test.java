package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GIDocumentHandlerV2Test {

    @Test
    void restoresExactlyTheExportedLotMovementWithoutChangingOriginalQuantity() {
        TestHandler handler = new TestHandler();

        DocumentResult result = handler.calculateSource(source("GI-SO", false));

        assertThat(result.getLotMasters()).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualByComparingTo("10");
            assertThat(lot.getAvailable()).isEqualByComparingTo("10");
        });
        assertThat(result.getItemWarehouses()).singleElement().satisfies(warehouse -> {
            assertThat(warehouse.getAvailable()).isEqualByComparingTo("10");
            assertThat(warehouse.getOnHand()).isEqualByComparingTo("10");
        });
        assertThat(result.getItemSites()).singleElement().satisfies(site ->
                assertThat(site.getAvailable()).isEqualByComparingTo("10"));
        assertThat(result.getLotHistories()).singleElement().satisfies(history -> {
            assertThat(history.getQuantity()).isEqualByComparingTo("4");
            assertThat(history.getCommand()).isEqualTo("INCREASE");
            assertThat(history.getInvTransactionId()).isEqualTo(2L);
            assertThat(history.getInvTransactionId()).isNotEqualTo(20L);
        });
        assertThat(result.getItemWarehouseHistories()).hasSize(1);
        assertThat(result.getItemSiteHistories()).hasSize(1);
    }

    @Test
    void restoresEveryLotWhenOneGiTransactionExportsMultipleLots() {
        TestHandler handler = new TestHandler();
        CancellationSourceData base = source("GI-SO", false);
        InvTransactionDTO transaction = base.transactionsByHeader().get(1L).getFirst();
        LotTransactionDTO firstMovement = transaction.getLotTransactions().getFirst();
        LotTransactionDTO secondMovement = new LotTransactionDTO();
        secondMovement.setId(21L); secondMovement.setInvTransactionId(2L); secondMovement.setLotId(100L);
        secondMovement.setItemId(3L); secondMovement.setSiteId(4L); secondMovement.setWarehouseId(5L);
        secondMovement.setUnit("EA"); secondMovement.setUnitBase("EA");
        secondMovement.setQuantity(new BigDecimal("3"));
        transaction.setLotTransactions(List.of(firstMovement, secondMovement));

        LotMasterDTO secondLot = new LotMasterDTO();
        secondLot.setId(100L); secondLot.setCode("LOT-2");
        secondLot.setQuantity(new BigDecimal("20"));
        secondLot.setAvailable(new BigDecimal("17"));
        secondLot.setUnitCost(BigDecimal.ONE);
        ItemWarehouseDTO warehouseBeforeCancel = base.warehousesByIdentity().values().iterator().next();
        warehouseBeforeCancel.setAvailable(new BigDecimal("23"));
        warehouseBeforeCancel.setOnHand(new BigDecimal("23"));
        base.sitesByIdentity().values().iterator().next().setAvailable(new BigDecimal("23"));

        CancellationSourceData multipleLots = new CancellationSourceData(
                base.headers(), base.transactionsByHeader(),
                Map.of(99L, base.lotsById().get(99L), 100L, secondLot),
                base.warehousesByIdentity(), base.sitesByIdentity(), base.accountsByTransaction(),
                base.apInvoicesByGrTransaction(), base.apInvoiceKeyByTransactionId(), false);

        DocumentResult result = handler.calculateSource(multipleLots);

        assertThat(result.getLotMasters()).hasSize(2).allSatisfy(lot ->
                assertThat(lot.getAvailable()).isEqualByComparingTo(lot.getQuantity()));
        assertThat(result.getLotHistories()).extracting(LotHistoryDTO::getQuantity)
                .containsExactlyInAnyOrder(new BigDecimal("4"), new BigDecimal("3"));
        assertThat(result.getItemWarehouseHistories()).hasSize(2);
        assertThat(result.getItemWarehouses()).singleElement().satisfies(warehouse -> {
            assertThat(warehouse.getAvailable()).isEqualByComparingTo("30");
            assertThat(warehouse.getOnHand()).isEqualByComparingTo("30");
        });
        assertThat(result.getItemSiteHistories()).singleElement().satisfies(history ->
                assertThat(history.getQuantity()).isEqualByComparingTo("7"));
        assertThat(result.getItemSites()).singleElement().satisfies(site ->
                assertThat(site.getAvailable()).isEqualByComparingTo("30"));
    }

    @Test
    void blocksGiReturnWhenReferencedGrTransactionHasApInvoice() {
        TestHandler handler = new TestHandler();
        assertThatThrownBy(() -> handler.validateSource(source("GI-RET", true)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void blocksMissingSiteBeforeCancellationDocumentIsCreated() {
        TestHandler handler = new TestHandler();
        CancellationSourceData valid = source("GI-SO", false);
        CancellationSourceData missingSite = new CancellationSourceData(
                valid.headers(), valid.transactionsByHeader(), valid.lotsById(),
                valid.warehousesByIdentity(), Map.of(), valid.accountsByTransaction(),
                valid.apInvoicesByGrTransaction(), valid.apInvoiceKeyByTransactionId(), false);

        assertThatThrownBy(() -> handler.validateSource(missingSite))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void cancellationKeepsPricingSnapshotsAndReversesManualVariance() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO sourceHeader = new InvHeaderDTO();
        sourceHeader.setId(1L);
        sourceHeader.setCode("GI-001");

        InvHeader cancelHeader = new InvHeader();
        cancelHeader.setId(11L);
        cancelHeader.setTransaction("GI");
        cancelHeader.setTransCode("GI-CANCEL");

        InvTransactionDTO source = new InvTransactionDTO();
        source.setId(2L);
        source.setItemId(3L);
        source.setSiteId(4L);
        source.setWarehouseId(5L);
        source.setLocationId(6L);
        source.setLocationPath("/5/6");
        source.setLocationType("LOCATION");
        source.setPricingMethod("MANUAL_SPECIFIC_COST");
        source.setQuantity(new BigDecimal("10"));
        source.setUnit("EA");
        source.setUnitCost(new BigDecimal("21"));
        source.setStandardCost(new BigDecimal("80"));
        source.setTotalAmount(new BigDecimal("210"));
        source.setCostVarianceAmount(new BigDecimal("50"));

        InvTransaction reversal = InvTransaction.ofDocumentCancel(
                context, sourceHeader, cancelHeader, source);

        assertThat(reversal.getPricingMethod()).isEqualTo("MANUAL_SPECIFIC_COST");
        assertThat(reversal.getLocationType()).isEqualTo("LOCATION");
        assertThat(reversal.getUnitCost()).isEqualByComparingTo("21");
        assertThat(reversal.getStandardCost()).isEqualByComparingTo("80");
        assertThat(reversal.getCostVarianceAmount()).isEqualByComparingTo("-50");

        LotTransactionDTO sourceLot = new LotTransactionDTO();
        sourceLot.setLotId(99L);
        sourceLot.setItemId(3L);
        sourceLot.setSiteId(4L);
        sourceLot.setWarehouseId(5L);
        sourceLot.setLocationId(6L);
        sourceLot.setLocationType("LOCATION");
        sourceLot.setUnit("EA");
        sourceLot.setQuantity(new BigDecimal("4"));
        sourceLot.setUnitCost(new BigDecimal("15"));
        sourceLot.setUnitCostAtTime(new BigDecimal("10"));
        sourceLot.setStandardCost(new BigDecimal("80"));

        LotTransaction reversedLot = LotTransaction.ofDocumentCancel(
                context, cancelHeader, reversal, sourceLot);

        assertThat(reversedLot.getUnitCost()).isEqualByComparingTo("15");
        assertThat(reversedLot.getUnitCostAtTime()).isEqualByComparingTo("10");
        assertThat(reversedLot.getStandardCost()).isEqualByComparingTo("80");
        assertThat(reversedLot.getLocationType()).isEqualTo("LOCATION");
    }

    private CancellationSourceData source(String transType, boolean invoiced) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(1L); header.setCode("GI-001"); header.setTransaction("GI"); header.setTransType(transType);

        LotTransactionDTO movement = new LotTransactionDTO();
        movement.setId(20L); movement.setInvTransactionId(2L); movement.setLotId(99L);
        movement.setItemId(3L); movement.setSiteId(4L); movement.setWarehouseId(5L);
        movement.setUnit("EA"); movement.setUnitBase("EA"); movement.setQuantity(new BigDecimal("4"));

        InvTransactionDTO tx = new InvTransactionDTO();
        tx.setId(2L); tx.setInvHeaderId(1L); tx.setItemId(3L); tx.setSiteId(4L);
        tx.setWarehouseId(5L); tx.setUnit("EA"); tx.setUnitBase("EA");
        tx.setLotTransactions(List.of(movement));

        LotMasterDTO lot = new LotMasterDTO();
        lot.setId(99L); lot.setCode("LOT-1"); lot.setQuantity(BigDecimal.TEN);
        lot.setAvailable(new BigDecimal("6")); lot.setUnitCost(BigDecimal.ONE);

        ItemWarehouseDTO warehouse = new ItemWarehouseDTO();
        warehouse.setId(7L); warehouse.setItemId(3L); warehouse.setSiteId(4L);
        warehouse.setWarehouseId(5L); warehouse.setUnit("EA");
        warehouse.setAvailable(new BigDecimal("6")); warehouse.setOnHand(new BigDecimal("6"));

        ItemSiteDTO site = new ItemSiteDTO();
        site.setId(8L); site.setItemId(3L); site.setSiteId(4L); site.setUnit("EA");
        site.setAvailable(new BigDecimal("6"));

        String invoiceKey = CancellationSourceData.invoiceKey("GR-001", 100L);
        return new CancellationSourceData(Map.of(1L, header), Map.of(1L, List.of(tx)),
                Map.of(99L, lot), Map.of(CancellationSourceData.warehouseKey(movement), warehouse),
                Map.of(CancellationSourceData.siteKey(false, movement), site), Map.of(),
                invoiced ? Map.of(invoiceKey, new ApInvoiceTransactionDTO()) : Map.of(),
                Map.of(2L, invoiceKey), false);
    }

    private static final class TestHandler extends GIDocumentHandlerV2 {
        @Override
        protected void validateDownstream(RequestContext context, CancellationSourceData source) {
            // Unit test tính toán; hàng rào truy vấn phụ thuộc được test riêng.
        }

        void validateSource(CancellationSourceData source) {
            validate(RequestContext.of(10L, "test"), source, true);
        }

        DocumentResult calculateSource(CancellationSourceData source) {
            return calculate(RequestContext.of(10L, "test"), source);
        }
    }
}
