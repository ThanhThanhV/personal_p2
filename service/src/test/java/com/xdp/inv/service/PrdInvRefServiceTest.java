package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.PrdInvRef;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.PrdInvRefRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrdInvRefServiceTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 100L;
    private static final Long TRANSACTION_ID = 200L;
    private static final Long ORDER_ID = 300L;
    private static final Long ITEM_ID = 400L;

    @Mock
    private InvHeaderRepo headerRepo;
    @Mock
    private InvTransactionRepo transactionRepo;
    @Mock
    private PrdInvRefRepo refRepo;

    private PrdInvRefService service;

    @BeforeEach
    void setUp() {
        service = new PrdInvRefService(headerRepo, transactionRepo, refRepo);
    }

    @Test
    void recordsApprovedMaterialIssueOnlyAfterApprovalHookCallsService() {
        stubDocument("GI-MATERIAL", null, transaction(null));
        when(refRepo.findAllByCompanyIdAndIdIn(org.mockito.ArgumentMatchers.eq(COMPANY_ID), anyCollection()))
                .thenReturn(List.of());

        service.recordApproved(context(), headerDto("GI-MATERIAL"));

        ArgumentCaptor<List<PrdInvRef>> rows = ArgumentCaptor.forClass(List.class);
        verify(refRepo).saveAll(rows.capture());
        assertThat(rows.getValue()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(TRANSACTION_ID);
            assertThat(row.getFlowType()).isEqualTo(PrdInvRef.MATERIAL_ISSUE);
            assertThat(row.getEntryType()).isEqualTo(PrdInvRef.NORMAL);
            assertThat(row.getEntrySign()).isEqualTo((short) 1);
            assertThat(row.getBaseQuantity()).isEqualByComparingTo("5");
        });
    }

    @Test
    void recordsMaterialReturnAndProductReceiptFlowTypes() {
        assertFlow("GR-MATERIAL", PrdInvRef.MATERIAL_RETURN);
        assertFlow("GR-PROD", PrdInvRef.PRODUCT_RECEIPT);
    }

    @Test
    void recordsCancellationAsSignedReversalOfMatchingOriginal() {
        InvTransaction cancellation = transaction(900L);
        stubDocument("GI-MATERIAL", "DOCUMENT-CANCEL", cancellation);
        PrdInvRef original = PrdInvRef.builder()
                .id(900L)
                .companyId(COMPANY_ID)
                .prdOrdId(ORDER_ID)
                .itemId(ITEM_ID)
                .transType("GI-MATERIAL")
                .entryType(PrdInvRef.NORMAL)
                .build();
        when(refRepo.findAllByCompanyIdAndIdIn(
                org.mockito.ArgumentMatchers.eq(COMPANY_ID), anyCollection()))
                .thenAnswer(invocation -> {
                    java.util.Collection<Long> ids = invocation.getArgument(1);
                    return ids.contains(900L) ? List.of(original) : List.of();
                });

        service.recordApproved(context(), headerDto("GI-MATERIAL"));

        ArgumentCaptor<List<PrdInvRef>> rows = ArgumentCaptor.forClass(List.class);
        verify(refRepo).saveAll(rows.capture());
        assertThat(rows.getValue()).singleElement().satisfies(row -> {
            assertThat(row.getEntryType()).isEqualTo(PrdInvRef.REVERSAL);
            assertThat(row.getEntrySign()).isEqualTo((short) -1);
            assertThat(row.getOriginalRefId()).isEqualTo(900L);
        });
    }

    @Test
    void rejectsCancellationWhenOriginalIsMissingOrDoesNotMatch() {
        stubDocument("GI-MATERIAL", "DOCUMENT-CANCEL", transaction(900L));
        when(refRepo.findAllByCompanyIdAndIdIn(
                org.mockito.ArgumentMatchers.eq(COMPANY_ID), anyCollection()))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.recordApproved(context(), headerDto("GI-MATERIAL")))
                .isInstanceOf(BusinessException.class);
        verify(refRepo, never()).saveAll(anyList());
    }

    @Test
    void retryDoesNotCreateDuplicateLedgerRow() {
        stubDocument("GI-MATERIAL", null, transaction(null));
        when(refRepo.findAllByCompanyIdAndIdIn(
                org.mockito.ArgumentMatchers.eq(COMPANY_ID), anyCollection()))
                .thenReturn(List.of(PrdInvRef.builder().id(TRANSACTION_ID).build()));

        service.recordApproved(context(), headerDto("GI-MATERIAL"));

        verify(refRepo, never()).saveAll(anyList());
    }

    @Test
    void ignoresNonProductionDocument() {
        service.recordApproved(context(), headerDto("GR-PO"));

        verify(headerRepo, never()).findByCompanyIdAndId(COMPANY_ID, HEADER_ID);
        verify(refRepo, never()).saveAll(anyList());
    }

    @Test
    void posMoiGhiLedgerTuSnapshotTruocKhiInsertHeader() {
        InvHeaderDTO header = headerDto("GR-PROD");
        header.setNew(true);
        header.setCode("BOM-GR-001");
        header.setStatus(1);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(null)));
        when(refRepo.findAllByCompanyIdAndIdIn(org.mockito.ArgumentMatchers.eq(COMPANY_ID), anyCollection()))
                .thenReturn(List.of());

        service.recordApproved(context(), header);

        verify(headerRepo, never()).findByCompanyIdAndId(COMPANY_ID, HEADER_ID);
        ArgumentCaptor<List<PrdInvRef>> rows = ArgumentCaptor.forClass(List.class);
        verify(refRepo).saveAll(rows.capture());
        assertThat(rows.getValue()).singleElement().satisfies(row -> {
            assertThat(row.getInvHeaderCode()).isEqualTo("BOM-GR-001");
            assertThat(row.getFlowType()).isEqualTo(PrdInvRef.PRODUCT_RECEIPT);
            assertThat(row.getId()).isEqualTo(TRANSACTION_ID);
        });
    }

    private void assertFlow(String transType, String expectedFlow) {
        stubDocument(transType, null, transaction(null));
        when(refRepo.findAllByCompanyIdAndIdIn(
                org.mockito.ArgumentMatchers.eq(COMPANY_ID), anyCollection()))
                .thenReturn(List.of());

        service.recordApproved(context(), headerDto(transType));

        ArgumentCaptor<List<PrdInvRef>> rows = ArgumentCaptor.forClass(List.class);
        verify(refRepo).saveAll(rows.capture());
        assertThat(rows.getValue().getFirst().getFlowType()).isEqualTo(expectedFlow);
        org.mockito.Mockito.reset(headerRepo, transactionRepo, refRepo);
    }

    private void stubDocument(String transType, String refType, InvTransaction transaction) {
        InvHeader header = InvHeader.builder()
                .id(HEADER_ID)
                .companyId(COMPANY_ID)
                .code("INV-001")
                .transType(transType)
                .refType(refType)
                .transDate(Instant.parse("2026-09-28T00:00:00Z"))
                .documentDate(Instant.parse("2026-09-28T00:00:00Z"))
                .build();
        when(headerRepo.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
                .thenReturn(Optional.of(header));
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
    }

    private InvTransaction transaction(Long refId) {
        return InvTransaction.builder()
                .id(TRANSACTION_ID)
                .companyId(COMPANY_ID)
                .invHeaderId(HEADER_ID)
                .refId(refId)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(ITEM_ID)
                .quantity(new BigDecimal("5"))
                .unit("EA")
                .baseQuantity(new BigDecimal("5"))
                .unitBase("EA")
                .siteId(10L)
                .warehouseId(20L)
                .build();
    }

    private InvHeaderDTO headerDto(String transType) {
        return InvHeaderDTO.builder().id(HEADER_ID).transType(transType).build();
    }

    private RequestContext context() {
        return RequestContext.of(COMPANY_ID, "tester");
    }
}
