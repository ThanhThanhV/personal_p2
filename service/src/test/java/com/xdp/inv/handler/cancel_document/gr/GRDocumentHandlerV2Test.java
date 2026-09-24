package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

class GRDocumentHandlerV2Test {
    @Test void usedLotQueryCoversGiAdjustmentAndTransferWithoutInvTransaction() throws Exception {
        Query queryAnnotation = LotTransactionRepo.class
                .getMethod("findUsedLotIds", Long.class, Set.class)
                .getAnnotation(Query.class);

        assertThat(queryAnnotation).isNotNull();
        assertThat(queryAnnotation.value())
                .contains("lt.companyId = :companyId", "lt.lotId IN :lotIds")
                .doesNotContain("invTransactionId", "invHeaderId", "refType", "refCode", "status");
    }

    @Test void downstreamLotUsageIsValidatedByBalanceAndTimelineInsteadOfBlanketLotIdBlock() {
        TestHandler handler = handler(Set.of(99L));
        assertThatCode(() -> handler.validateSource(source(false, false))).doesNotThrowAnyException();
    }
    @Test void blocksChangedLotBalance() {
        TestHandler handler = handler(Set.of());
        assertThatThrownBy(() -> handler.validateSource(source(true, false))).isInstanceOf(BusinessException.class);
    }
    @Test void blocksApInvoice() {
        TestHandler handler = handler(Set.of());
        assertThatThrownBy(() -> handler.validateSource(source(false, true))).isInstanceOf(BusinessException.class);
    }
    @Test void sharedLotAllowsCancellingOnlyTheSourceReceiptQuantity() {
        TestHandler handler = handler(Set.of());
        CancellationSourceData source = source(false, false);
        source.transactionsByHeader().get(1L).get(0).setQuantity(BigDecimal.ONE);
        assertThatCode(() -> handler.validateSource(source)).doesNotThrowAnyException();
    }

    @Test void sharedLotSubtractsReceiptDeltaWithoutOwningWholeMaster() {
        TestHandler handler = handler(Set.of());
        CancellationSourceData source = source(false, false);
        source.lotsById().get(99L).setQuantity(new BigDecimal("30"));
        source.lotsById().get(99L).setAvailable(new BigDecimal("20"));

        var result = handler.calculateSource(source);

        assertThat(result.getLotMasters()).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualByComparingTo("30");
            assertThat(lot.getAvailable()).isEqualByComparingTo("10");
        });
    }

    @Test void reversesUntouchedReceiptQuantitiesBeforeTimelinePlanning() {
        TestHandler handler = handler(Set.of());
        CancellationSourceData source = source(false, false);

        var result = handler.calculateSource(source);

        assertThat(result.getLotMasters()).singleElement().satisfies(lot -> {
            assertThat(lot.getAvailable()).isEqualByComparingTo("0");
            // Planner mới là nơi giảm quantity gốc sau khi ghép đúng timeline.
            assertThat(lot.getQuantity()).isEqualByComparingTo("10");
        });
        assertThat(result.getItemWarehouses()).singleElement().satisfies(warehouse -> {
            assertThat(warehouse.getAvailable()).isEqualByComparingTo("0");
            assertThat(warehouse.getOnHand()).isEqualByComparingTo("0");
        });
        assertThat(result.getItemSites()).singleElement().satisfies(site ->
                assertThat(site.getAvailable()).isEqualByComparingTo("0"));
        assertThat(result.getLotHistories()).singleElement().satisfies(history ->
                assertThat(history.getCommand()).isEqualTo("DECREASE"));
    }

    @Test void cancellationUsesBaseUnitCostWithoutChangingSourceUnitSnapshot() {
        TestHandler handler = handler(Set.of());
        CancellationSourceData source = source(false, false);
        InvTransactionDTO transaction = source.transactionsByHeader().get(1L).getFirst();
        transaction.setUnit("BOX");
        transaction.setQuantity(new BigDecimal("2"));
        transaction.setUnitBase("EA");
        transaction.setBaseQuantity(new BigDecimal("10"));
        transaction.setUnitCost(new BigDecimal("100"));
        transaction.setTotalAmount(new BigDecimal("200"));

        var result = handler.calculateSource(source);

        assertThat(result.getLotHistories()).singleElement().satisfies(history -> {
            assertThat(history.getQuantity()).isEqualByComparingTo("10");
            assertThat(history.getUnitCost()).isEqualByComparingTo("20");
            assertThat(history.getTotalAmount()).isEqualByComparingTo("200");
        });
        assertThat(transaction.getUnit()).isEqualTo("BOX");
        assertThat(transaction.getQuantity()).isEqualByComparingTo("2");
    }

    private TestHandler handler(Set<Long> used) {
        TestHandler handler = new TestHandler();
        LotTransactionRepo repo = mock(LotTransactionRepo.class);
        when(repo.findUsedLotIds(10L, Set.of(99L))).thenReturn(used);
        handler.setLotTransactionRepo(repo);
        return handler;
    }

    private CancellationSourceData source(boolean changed, boolean invoiced) {
        InvHeaderDTO header = new InvHeaderDTO(); header.setId(1L); header.setCode("GR-001"); header.setTransaction("GR");
        InvTransactionDTO tx = new InvTransactionDTO(); tx.setId(2L); tx.setInvHeaderId(1L); tx.setLotId(99L);
        tx.setItemId(3L); tx.setSiteId(4L); tx.setWarehouseId(5L); tx.setUnit("EA"); tx.setQuantity(BigDecimal.TEN);
        LotMasterDTO lot = new LotMasterDTO(); lot.setId(99L); lot.setCode("LOT-1"); lot.setQuantity(BigDecimal.TEN);
        lot.setAvailable(changed ? BigDecimal.ONE : BigDecimal.TEN);
        ItemWarehouseDTO warehouse = new ItemWarehouseDTO(); warehouse.setId(7L); warehouse.setItemId(3L);
        warehouse.setSiteId(4L); warehouse.setWarehouseId(5L); warehouse.setUnit("EA");
        warehouse.setAvailable(BigDecimal.TEN); warehouse.setOnHand(BigDecimal.TEN);
        ItemSiteDTO site = new ItemSiteDTO(); site.setId(8L); site.setItemId(3L); site.setSiteId(4L);
        site.setUnit("EA"); site.setAvailable(BigDecimal.TEN);
        String invoiceKey = CancellationSourceData.invoiceKey("GR-001", 2L);
        return new CancellationSourceData(Map.of(1L, header), Map.of(1L, List.of(tx)), Map.of(99L, lot),
                Map.of(CancellationSourceData.warehouseKey(tx), warehouse),
                Map.of(CancellationSourceData.siteKey(false, tx), site), Map.of(),
                invoiced ? Map.of(invoiceKey, new ApInvoiceTransactionDTO()) : Map.of(), Map.of(2L, invoiceKey), false);
    }

    private static final class TestHandler extends GRDocumentHandlerV2 {
        void setLotTransactionRepo(LotTransactionRepo repo) { this.lotTransactionRepo = repo; }
        void validateSource(CancellationSourceData source) { validate(RequestContext.of(10L, "test"), source, true); }
        com.xdp.inv.handler.cancel_document.DocumentResult calculateSource(CancellationSourceData source) {
            return calculate(RequestContext.of(10L, "test"), source);
        }
    }
}
