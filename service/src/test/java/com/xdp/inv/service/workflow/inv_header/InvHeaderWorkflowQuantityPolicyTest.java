package com.xdp.inv.service.workflow.inv_header;

import org.mockito.Mockito;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class InvHeaderWorkflowQuantityPolicyTest {
    private final RequestContext context = RequestContext.of(137L, "approver");
    private final InvTransactionService transactions = mock(InvTransactionService.class);
    private final InvTransactionRepo transactionRepo = mock(InvTransactionRepo.class);
    private final LotTransactionRepo lotRepo = mock(LotTransactionRepo.class);
    private final InvAccountingRepo accounting = mock(InvAccountingRepo.class);
    private final MdInventoryCatalog items = mock(MdInventoryCatalog.class);
    private final InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
    private final GrPoRefService grPo = mock(GrPoRefService.class);
    private final MdItemExchangeService mdItemExchangeService = spy(new MdItemExchangeService(Mockito.mock(MdInventoryCatalog.class), new ScmProperties()));
    private final InvHeaderSubmissionValidator policies = new InvHeaderSubmissionValidator(
            lotRepo, transactionRepo, null, null, documents, null, provider(mdItemExchangeService),
            provider(transactions), provider(accounting), provider(items), null, provider(mock(SiteService.class)));

    @ParameterizedTest
    @CsvSource({"GR,DIRECT", "GI,DIRECT", "TRANSFER,DIRECT", "ADJ-IN,DIRECT", "ADJ-OUT,DIRECT",
            "ADJ-IN,AUDIT", "ADJ-OUT,AUDIT"})
    void submissionRejectsDecimalsWhenWholeOnlyAndAcceptsThemAfterPolicyChanges(String transaction, String type) {
        InvTransaction row = row("0.585");
        InvHeader header = InvHeader.builder().id(100L).transaction(transaction).transType(transaction)
                .type(type).build();
        ItemDTO item = item(true);
        doReturn(Map.of(10L, item)).when(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(10L));
        if (transaction.startsWith("ADJ")) {
            when(lotRepo.findByCompanyIdAndInvHeaderId(137L, 100L))
                    .thenAnswer(call -> Stream.of(lot(row, "source", 30L, 50L)));
            if (!"AUDIT".equals(type)) {
                when(transactionRepo.findByCompanyIdAndInvHeaderId(137L, 100L))
                        .thenAnswer(call -> Stream.of(row));
            }
        } else {
            when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(row));
            if ("TRANSFER".equals(transaction)) {
                when(documents.findLotTransactions(context, 100L)).thenReturn(List.of(
                        lot(row, "source", 30L, 50L), lot(row, "target", 31L, 0L)));
                when(accounting.getInvAccounting(137L, Set.of(1L))).thenAnswer(call -> Stream.empty());
            }
        }

        assertWholeQuantityFailure(() -> policies.validateTransaction(context, header));
        verifyNoInteractions(items);
        item.getExchanges().getFirst().setWholeQuantityOnly(false);
        policies.validateTransaction(context, header);

        verify(mdItemExchangeService, times(2)).loadMdItemsWithExchanges(context, Set.of(10L));
        verify(items).validateActiveItems(context, Set.of(10L));
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("0.585");
    }

    @ParameterizedTest
    @CsvSource({"GR,GR", "GR,GR-PROD", "GR,GR-MATERIAL", "GI,GI", "GI,GI-MATERIAL",
            "TRANSFER,TRANSFER", "ADJ-IN,ADJ-IN", "ADJ-OUT,ADJ-OUT"})
    void approvalRechecksInputEvenWithCompleteStoredSnapshotBeforeOtherSideEffects(
            String transaction, String transType) {
        InvTransaction row = row("0.585");
        // Snapshot dùng tỷ lệ cũ phải được giữ nguyên dù cấu hình hiện tại đã đổi.
        row.setBaseQuantity(new BigDecimal("123.456"));
        ItemDTO item = item(true);
        when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(row));
        doReturn(Map.of(10L, item)).when(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(10L));
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).status(ApplicationConstants.STATUS_PENDING)
                .transaction(transaction).transType(transType).type("DIRECT").build();
        when(documents.getById(context, 100L)).thenReturn(header);
        InvHeaderCompletionValidator completion = new InvHeaderCompletionValidator(documents, grPo, null,
                provider(null), provider(null), provider(null), policies, mock(InventoryDocumentValidator.class));

        assertWholeQuantityFailure(() -> completion.validate(context, ApplicationConstants.STATUS_APPROVED, 100L));
        verifyNoInteractions(grPo);
        item.getExchanges().getFirst().setWholeQuantityOnly(false);
        assertThat(completion.validate(context, ApplicationConstants.STATUS_APPROVED, 100L)).isSameAs(header);

        verify(mdItemExchangeService, times(2)).loadMdItemsWithExchanges(context, Set.of(10L));
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("123.456");
        assertThat(row.getQuantity()).isEqualByComparingTo("0.585");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void legacyAuditApprovalChecksLotOnlyRowsIncludingNegativeMovement(String transaction) {
        when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of());
        InvTransaction row = row("-0.585");
        when(lotRepo.findByCompanyIdAndInvHeaderId(137L, 100L))
                .thenAnswer(call -> Stream.of(lot(row, "source", 30L, 50L)));
        ItemDTO item = item(true);
        doReturn(Map.of(10L, item)).when(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(10L));
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transaction(transaction).build();
        assertWholeQuantityFailure(() -> policies.validateQuantitiesForApproval(context, header));
        item.getExchanges().getFirst().setWholeQuantityOnly(false);
        policies.validateQuantitiesForApproval(context, header);
    }

    @ParameterizedTest
    @CsvSource({"1,1", "2,3", "2,4"})
    void alreadyApprovedAndNonApprovalCallbacksDoNotRevalidate(Integer storedStatus, Integer targetStatus) {
        when(documents.getById(context, 100L)).thenReturn(InvHeaderDTO.builder().id(100L)
                .transaction("GR").status(storedStatus).build());
        InvHeaderCompletionValidator completion = new InvHeaderCompletionValidator(documents, grPo, null,
                provider(null), provider(null), provider(null), policies, mock(InventoryDocumentValidator.class));
        completion.validate(context, targetStatus, 100L);
        verifyNoInteractions(transactions, mdItemExchangeService, lotRepo);
    }

    @Test
    void documentReversalDoesNotApplyNewQuantityPolicyToHistoricalMovement() {
        policies.validateQuantitiesForApproval(context, InvHeaderDTO.builder().id(100L).transaction("GI")
                .refType(ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()).build());
        verifyNoInteractions(transactions, mdItemExchangeService, lotRepo);
    }

    @Test
    void approvalUsesEnteredUnitPolicyWithoutApplyingTargetUnitPolicyOrCurrentRate() {
        InvTransaction row = row("1.5");
        row.setUnit("BOX");
        row.setBaseQuantity(new BigDecimal("123.456"));
        ItemDTO item = item(true);
        ItemExchangeDTO box = ItemExchangeDTO.builder().fromUnit("BOX").toUnit("KG")
                .rate(new BigDecimal("999")).wholeQuantityOnly(false).status(1).build();
        item.setExchanges(List.of(item.getExchanges().getFirst(), box));
        when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(row));
        doReturn(Map.of(10L, item)).when(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(10L));
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transaction("GR").build();

        policies.validateQuantitiesForApproval(context, header);
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("123.456");
        box.setWholeQuantityOnly(true);
        assertWholeQuantityFailure(() -> policies.validateQuantitiesForApproval(context, header));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT", "TRANSFER"})
    void wholeQuantitiesWithTrailingZeroesRemainValid(String transaction) {
        InvTransaction row = row("5.000");
        when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(row));
        doReturn(Map.of(10L, item(true))).when(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(10L));
        policies.validateQuantitiesForApproval(context, InvHeaderDTO.builder().id(100L)
                .transaction(transaction).build());
        assertThat(row.getQuantity()).isEqualByComparingTo("5.000");
    }

    @Test
    void approvalLoadsPoliciesForAllItemsInOneBatch() {
        InvTransaction first = row("0.585");
        InvTransaction second = row("0.125");
        second.setId(2L);
        second.setItemId(11L);
        ItemDTO otherItem = item(false);
        otherItem.setId(11L);
        when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(first, second));
        doReturn(Map.of(10L, item(false), 11L, otherItem)).when(mdItemExchangeService)
                .loadMdItemsWithExchanges(context, Set.of(10L, 11L));
        policies.validateQuantitiesForApproval(context, InvHeaderDTO.builder().id(100L).transaction("GR").build());
        verify(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(10L, 11L));
        verifyNoMoreInteractions(mdItemExchangeService);
    }

    private static InvTransaction row(String quantity) {
        return InvTransaction.builder().id(1L).itemId(10L).siteId(20L).warehouseId(30L)
                .toSiteId(20L).toWarehouseId(31L).unit("KG").quantity(new BigDecimal(quantity))
                .unitBase("KG").baseQuantity(new BigDecimal(quantity)).pricingMethod("FIFO").unitCost(BigDecimal.TEN)
                .totalAmount(BigDecimal.TEN).build();
    }

    private static LotTransaction lot(InvTransaction row, String type, Long warehouseId, Long lotId) {
        return LotTransaction.builder().id(warehouseId).invTransactionId(1L).itemId(10L).siteId(20L)
                .warehouseId(warehouseId).lotId(lotId).unit("KG").refType(type).refCode("PAIR-1")
                .quantity(row.getQuantity()).build();
    }

    private static ItemDTO item(boolean wholeOnly) {
        return ItemDTO.builder().id(10L).companyId(137L).code("MATERIAL").unit("KG")
                .exchanges(List.of(ItemExchangeDTO.builder().fromUnit("KG").toUnit("KG")
                        .rate(BigDecimal.ONE).wholeQuantityOnly(wholeOnly).status(1).build())).build();
    }

    private static void assertWholeQuantityFailure(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(
                        ApplicationConstants.ValidationCode.item_exchange_whole_quantity_required.getCode()));
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(value);
        return provider;
    }
}
