package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.ReceiptExpiryService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HistoricalStockSubmissionTest {

    @ParameterizedTest
    @CsvSource({"GR,false", "GI,true", "ADJ-IN,true", "ADJ-OUT,true", "TRANSFER,true"})
    void submissionUsesOneVietnamTimeBeforePeriodAndStockChecks(String transaction, boolean fillsTime) {
        RequestContext context = RequestContext.of(137L, "test");
        Instant midnight = Instant.parse("2026-09-30T00:00:00+07:00");
        Instant now = Instant.parse("2026-11-10T17:41:48+07:00");
        Instant filled = Instant.parse("2026-09-30T17:41:48+07:00");
        InvHeader header = InvHeader.builder().id(100L).companyId(137L).code("TEST-100")
                .transaction(transaction).transType(transaction).status(ApplicationConstants.STATUS_NEW)
                .transDate(midnight).build();
        InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
        when(documents.findById(context, 100L)).thenReturn(header);
        SupportService support = mock(SupportService.class);
        IllegalStateException stopped = new IllegalStateException("stop before external workflow");
        doThrow(stopped).when(support).checkIsOpenPeriod(eq(context), any(), any());
        InvHeaderSubmissionService service = new InvHeaderSubmissionService(documents,
                mock(InvHeaderSubmissionValidator.class), mock(InvHeaderWorkflowSnapshotService.class),
                mock(InvHeaderWorkflowResources.class), mock(InvHeaderWriter.class), mock(InvTransactionRepo.class),
                null, support, mock(SerialFacade.class), null, mock(GrPoRefService.class),
                mock(ReceiptExpiryService.class), mock(WorkflowService.class), null, null, null, null, null,
                mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class), mock(StockLimitService.class));

        try (MockedStatic<Instant> clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(now);
            assertThatThrownBy(() -> service.submit(context, 100L)).isSameAs(stopped);
        }

        ArgumentCaptor<Instant> checked = ArgumentCaptor.forClass(Instant.class);
        verify(support).checkIsOpenPeriod(eq(context), any(), checked.capture());
        assertThat(checked.getValue()).isEqualTo(fillsTime ? filled : midnight);
        assertThat(header.getTransDate()).isEqualTo(checked.getValue());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT", "TRANSFER"})
    void itemSiteOrDuplicateFailureStopsBeforeSerialClaimsAndWorkflow(String transaction) {
        RequestContext context = RequestContext.of(137L, "test");
        InvHeader header = InvHeader.builder().id(100L).companyId(137L).code("TEST-100")
                .transaction(transaction).transType(transaction).status(5).build();
        InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
        when(documents.findById(context, 100L)).thenReturn(header);
        SerialFacade serials = mock(SerialFacade.class);
        WorkflowService workflow = mock(WorkflowService.class);
        InvHeaderWriter writer = mock(InvHeaderWriter.class);
        HistoricalStockValidator historical = mock(HistoricalStockValidator.class);
        InventoryDocumentValidator inventory = mock(InventoryDocumentValidator.class);
        BusinessException failure = new BusinessException(ValidationCode.inv_header_duplicate_item_storage);
        doThrow(failure).when(inventory).validate(eq(context), any(InventoryDocumentValidator.Document.class));
        InvHeaderSubmissionService service = new InvHeaderSubmissionService(documents,
                mock(InvHeaderSubmissionValidator.class), mock(InvHeaderWorkflowSnapshotService.class),
                mock(InvHeaderWorkflowResources.class), writer, mock(InvTransactionRepo.class), null,
                mock(SupportService.class), serials, null, mock(GrPoRefService.class),
                mock(ReceiptExpiryService.class), workflow, null, null, null, null, null, historical, inventory, mock(StockLimitService.class));
        assertThatThrownBy(() -> service.submit(context, 100L)).isSameAs(failure);
        verifyNoInteractions(serials, workflow, writer, historical);
    }
    @ParameterizedTest
    @ValueSource(strings = {"GI", "ADJ-OUT", "TRANSFER"})
    void historicalFailureStopsSubmissionBeforeSerialClaimsAndExternalWorkflow(String transaction) {
        RequestContext context = RequestContext.of(137L, "test");
        InvHeader header = InvHeader.builder().id(100L).companyId(137L).code("TEST-100")
                .transaction(transaction).transType(transaction).status(5)
                .transDate(Instant.parse("2026-10-27T02:00:00Z")).build();
        InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
        when(documents.findById(context, 100L)).thenReturn(header);
        InvHeaderSubmissionValidator validator = mock(InvHeaderSubmissionValidator.class);
        InvHeaderWorkflowResources resources = mock(InvHeaderWorkflowResources.class);
        InvHeaderWriter writer = mock(InvHeaderWriter.class);
        InvTransactionRepo rows = mock(InvTransactionRepo.class);
        SerialFacade serials = mock(SerialFacade.class);
        GrPoRefService grPo = mock(GrPoRefService.class);
        WorkflowService workflow = mock(WorkflowService.class);
        HistoricalStockValidator historical = mock(HistoricalStockValidator.class);
        BusinessException failure = new BusinessException(ValidationCode.inv_header_historical_stock_insufficient);
        doThrow(failure).when(historical).validate(eq(context), any(HistoricalStockValidator.Document.class));
        InvHeaderSubmissionService service = new InvHeaderSubmissionService(documents, validator,
                mock(InvHeaderWorkflowSnapshotService.class), resources, writer, rows, null,
                mock(SupportService.class), serials, null, grPo, mock(ReceiptExpiryService.class), workflow,
                null, null, null, null, null, historical, mock(InventoryDocumentValidator.class), mock(StockLimitService.class));
        assertThatThrownBy(() -> service.submit(context, 100L)).isSameAs(failure);
        verify(validator).validateTransaction(context, header);
        verify(rows).flush();
        verifyNoInteractions(serials, grPo, workflow, resources, writer);
    }
}
