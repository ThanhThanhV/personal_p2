package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra điều phối lớp nền; phép tính đảo tồn có bộ test GR/GI riêng. */
class CancellationSingleWriteLifecycleTest {
    final RequestContext context = RequestContext.of(137L, "tester");
    final InvHeaderWriter writer = mock(InvHeaderWriter.class);
    final InvHeaderService headerService = mock(InvHeaderService.class);
    final Fixture handler = new Fixture();

    CancellationSingleWriteLifecycleTest() {
        handler.sourceLoader = mock(CancellationSourceLoader.class);
        handler.lockManager = mock(CancellationLockManager.class);
        handler.planWriter = mock(CancellationPlanWriter.class);
        handler.headerRepo = mock(InvHeaderRepo.class);
        handler.transactionRepo = mock(InvTransactionRepo.class);
        handler.supportService = mock(SupportService.class);
        handler.accountUsageValidator = mock(AccountUsageValidator.class);
        handler.serialFacade = mock(SerialFacade.class);
        CancellationSourceData source = new CancellationSourceData(Map.of(), Map.of(), Map.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), false);
        when(handler.sourceLoader.load(eq(context), anyList())).thenReturn(source);
        when(handler.sourceLoader.load(eq(context), anyList(), eq(false))).thenReturn(source);
        when(headerService.generateCancelCode(eq(context), any())).thenReturn("GI-POS-CANCEL");
    }

    @Test void posTaoDuyetKhongLuuNewPendingVaChiChuyenHeaderCuoiChoPlanWriter() {
        List<InvHeaderDTO> cancels = handler.createAndApprove(context, List.of(sourceHeader()));

        assertThat(cancels).singleElement().satisfies(cancel -> {
            assertThat(cancel.getRefCode()).isEqualTo("GI-POS-SOURCE");
            assertThat(cancel.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
            assertThat(cancel.isNew()).isTrue();
        });
        var order = inOrder(handler.transactionRepo, handler.lockManager, handler.serialFacade, handler.planWriter);
        order.verify(handler.transactionRepo).saveAll(anyList());
        order.verify(handler.transactionRepo).flush();
        order.verify(handler.lockManager).ensureNewApprovable(context, cancels);
        order.verify(handler.serialFacade).reverseDocuments(context, cancels);
        order.verify(handler.planWriter).write(eq(context), eq(cancels), any(), any());
        verify(handler.lockManager, never()).ensureApprovable(any(), anyList());
        verifyNoInteractions(writer);
        verify(handler.headerRepo, never()).save(any());
        verify(handler.headerRepo, never()).saveAll(anyList());
    }

    @Test void taoPhieuHuyThuongLuuHeaderSauKhiFlushChiTietVaKhongDaoTon() {
        handler.create(context, List.of(sourceHeader()), "cancel");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InvHeaderDTO>> headers = ArgumentCaptor.forClass(List.class);
        var order = inOrder(handler.transactionRepo, writer);
        order.verify(handler.transactionRepo).saveAll(anyList());
        order.verify(handler.transactionRepo).flush();
        order.verify(writer).saveAll(eq(context), headers.capture());
        assertThat(headers.getValue()).singleElement().satisfies(header -> {
            assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_NEW);
            assertThat(header.isNew()).isTrue();
        });
        verifyNoInteractions(handler.planWriter, handler.serialFacade);
    }

    private InvHeaderDTO sourceHeader() {
        return InvHeaderDTO.builder().id(1L).companyId(137L).code("GI-POS-SOURCE")
                .transCode("POS").transType("GI-POS").transaction("GI")
                .status(ApplicationConstants.STATUS_APPROVED).transDate(Instant.parse("2026-10-22T08:00:00Z"))
                .build();
    }

    class Fixture extends AbstractDocumentHandlerV2 {
        @Override public String getType() { return "GI"; }
        @Override protected InvHeaderWriter headerWriter() { return writer; }
        @Override protected InvHeaderService headerService() { return headerService; }
        @Override protected void validate(RequestContext ctx, CancellationSourceData source, boolean creating) {}
        @Override protected void buildCreationDetails(RequestContext ctx, InvHeaderDTO sourceHeader,
                InvTransactionDTO sourceTransaction, InvHeader cancelHeader, InvTransaction cancelTransaction,
                DocumentResult creation) {}
        @Override protected DocumentResult calculate(RequestContext ctx, CancellationSourceData source) {
            return new DocumentResult();
        }
    }
}
