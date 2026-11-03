package com.xdp.inv.service.workflow.inv_header;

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
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HistoricalStockSubmissionTest {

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
                mock(ReceiptExpiryService.class), workflow, null, null, null, null, null, historical, inventory);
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
                null, null, null, null, null, historical, mock(InventoryDocumentValidator.class));
        assertThatThrownBy(() -> service.submit(context, 100L)).isSameAs(failure);
        verify(validator).validateTransaction(context, header);
        verify(rows).flush();
        verifyNoInteractions(serials, grPo, workflow, resources, writer);
    }
}
