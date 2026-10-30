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
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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

    @Test
    void posTaoDuyetKhongLuuNewPendingVaChiChuyenHeaderCuoiChoPlanWriter() {
        List<InvHeaderDTO> cancels = handler.createAndApprove(context, List.of(sourceHeader()));

        assertThat(cancels).singleElement().satisfies(cancel -> {
            assertThat(cancel.getRefCode()).isEqualTo("GI-POS-SOURCE");
            assertThat(cancel.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
            assertThat(cancel.isNew()).isTrue();
        });
        InOrder order = inOrder(handler.transactionRepo, handler.lockManager, handler.serialFacade, handler.planWriter);
        order.verify(handler.transactionRepo).saveAll(anyList());
        order.verify(handler.transactionRepo).flush();
        order.verify(handler.lockManager).ensureNewApprovable(context, cancels);
        order.verify(handler.serialFacade).reverseDocuments(context, cancels);
        order.verify(handler.planWriter).write(eq(context), eq(cancels), any(), any());
        verify(handler.planWriter, never()).validate(any(), any());
        verify(handler.lockManager, never()).ensureApprovable(any(), anyList());
        verifyNoInteractions(writer);
        verify(handler.headerRepo, never()).save(any());
        verify(handler.headerRepo, never()).saveAll(anyList());
    }

    @Test
    void taoPhieuHuyThuongLuuHeaderSauKhiFlushChiTietVaKhongDaoTon() {
        handler.create(context, List.of(sourceHeader()), "cancel");
        assertThat(handler.creationValidationCalled).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InvHeaderDTO>> headers = ArgumentCaptor.forClass(List.class);
        InOrder order = inOrder(handler.planWriter, handler.transactionRepo, writer);
        order.verify(handler.planWriter).validate(eq(context), any());
        order.verify(handler.transactionRepo).saveAll(anyList());
        order.verify(handler.transactionRepo).flush();
        order.verify(writer).saveAll(eq(context), headers.capture());
        assertThat(headers.getValue()).singleElement().satisfies(header -> {
            assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_NEW);
            assertThat(header.isNew()).isTrue();
        });
        verify(handler.planWriter).validate(eq(context), any());
        verify(handler.planWriter, never()).write(any(), anyList(), any(), any());
        verifyNoInteractions(handler.serialFacade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"repost", "REPOST", "RePoSt"})
    void repostValidatesTheSourceAndPreviewsInventoryBeforeWriting(String action) {
        // Ngoại lệ bỏ validate nguồn chỉ là tạm thời; job giá kỳ hiện phải qua cùng hàng rào dữ liệu.
        handler.validationOrder = mock(Runnable.class);
        handler.create(context, List.of(sourceHeader()), action);

        assertThat(handler.creationValidationCalled).isTrue();
        InOrder order = inOrder(handler.validationOrder, handler.planWriter, headerService,
                handler.transactionRepo, writer);
        order.verify(handler.validationOrder).run();
        order.verify(handler.planWriter).validate(eq(context), any());
        order.verify(headerService).generateCancelCode(eq(context), any());
        order.verify(handler.transactionRepo).saveAll(anyList());
        order.verify(handler.transactionRepo).flush();
        order.verify(writer).saveAll(eq(context), argThat(headers -> headers.size() == 1
                && ApplicationConstants.RefType.DOCUMENT_REPOST.getValue().equals(headers.getFirst().getRefType())));
        verify(handler.headerRepo, never()).existsAllByCompanyIdAndRefCodeInAndStatusIn(any(), any(), any());
        verifyNoInteractions(handler.serialFacade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancel", "repost", "REPOST", "RePoSt"})
    void sourceValidationFailureStopsCreationBeforePreviewCodeGenerationAndAllWrites(String action) {
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.inv_header_validate_not_found_transaction);
        handler.sourceValidationFailure = failure;

        assertThatThrownBy(() -> handler.create(context, List.of(sourceHeader()), action)).isSameAs(failure);

        assertThat(handler.creationValidationCalled).isTrue();
        verifyNoInteractions(handler.planWriter, headerService, handler.transactionRepo, writer,
                handler.accountUsageValidator, handler.serialFacade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancel", "repost", "REPOST", "RePoSt"})
    void createRejectsReplayFailureBeforeWritingAnyCancellationRows(String action) {
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.inv_header_cancel_negative_warehouse);
        doThrow(failure).when(handler.planWriter).validate(eq(context), any());

        assertThatThrownBy(() -> handler.create(context, List.of(sourceHeader()), action))
                .isSameAs(failure);
        assertThat(handler.creationValidationCalled).isTrue();
        verifyNoInteractions(headerService, handler.transactionRepo, writer,
                handler.accountUsageValidator, handler.serialFacade);
    }

    @Test
    void submissionCheckReplaysHistoryWithoutWritingInventory() {
        InvHeader cancel = InvHeader.builder().id(2L).companyId(137L).code("GI-CANCEL")
                .transaction("GI").transType("GI-POS").refCode("GI-POS-SOURCE")
                .refType("DOCUMENT-CANCEL").status(ApplicationConstants.STATUS_NEW)
                .transDate(sourceHeader().getTransDate()).build();
        handler.checkValidate(context, cancel);
        verify(handler.planWriter).validate(eq(context), any());
        verify(handler.planWriter, never()).write(any(), anyList(), any(), any());
        verifyNoInteractions(handler.transactionRepo, writer, handler.serialFacade);
    }

    private InvHeaderDTO sourceHeader() {
        return InvHeaderDTO.builder().id(1L).companyId(137L).code("GI-POS-SOURCE")
                .transCode("POS").transType("GI-POS").transaction("GI")
                .status(ApplicationConstants.STATUS_APPROVED).transDate(Instant.parse("2026-10-22T08:00:00Z"))
                .build();
    }

    class Fixture extends AbstractDocumentHandlerV2 {
        boolean creationValidationCalled;
        BusinessException sourceValidationFailure;
        Runnable validationOrder;

        @Override
        public String getType() {
            return "GI";
        }

        @Override
        protected InvHeaderWriter headerWriter() {
            return writer;
        }

        @Override
        protected InvHeaderService headerService() {
            return headerService;
        }

        @Override
        protected void validate(RequestContext ctx, CancellationSourceData source, boolean creating) {
            creationValidationCalled |= creating;
            if (creating && validationOrder != null) {
                validationOrder.run();
            }
            if (sourceValidationFailure != null) {
                throw sourceValidationFailure;
            }
        }

        @Override
        protected void buildCreationDetails(RequestContext ctx, InvHeaderDTO sourceHeader,
                                            InvTransactionDTO sourceTransaction, InvHeader cancelHeader,
                                            InvTransaction cancelTransaction, DocumentResult creation) {
            // Fixture không có chi tiết kho; các test tập trung vào thứ tự validate và điểm ghi chung.
        }

        @Override
        protected DocumentResult calculate(RequestContext ctx, CancellationSourceData source) {
            return new DocumentResult();
        }
    }
}
