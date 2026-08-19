package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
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
        void validateSource(CancellationSourceData source) {
            validate(RequestContext.of(10L, "test"), source, true);
        }

        DocumentResult calculateSource(CancellationSourceData source) {
            return calculate(RequestContext.of(10L, "test"), source);
        }
    }
}
