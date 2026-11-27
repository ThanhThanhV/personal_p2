package com.xdp.inv.service.header.posting;

import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.service.*;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.model.LogSyncData;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.mockito.ArgumentCaptor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import org.junit.jupiter.api.Test;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvHeaderPostingServiceTest {
    final InvHeaderWriter writer = mock(InvHeaderWriter.class);
    final EntityManager entityManager = mock(EntityManager.class);
    final InvAccountingService accounting = mock(InvAccountingService.class);
    final CalculationHandlerFactory calculations = mock(CalculationHandlerFactory.class);
    final DocumentHandlerFactory documents = mock(DocumentHandlerFactory.class);
    final LogSyncDataService logs = mock(LogSyncDataService.class);
    final IntegrationService integration = mock(IntegrationService.class);
    final PrdInvRefService ledger = mock(PrdInvRefService.class);
    final GiDoReferenceService sales = mock(GiDoReferenceService.class);
    final InvHeaderPostingService service = new InvHeaderPostingService(mock(SupportService.class),
            mock(AccountUsageValidator.class), ledger, writer, entityManager, provider(accounting),
            provider(calculations), provider(documents), provider(mock(WmsGiExecutionPolicyService.class)),
            provider(mock(WmsTaskService.class)), provider(mock(ItemWarehouseAllocationService.class)),
            provider(logs), provider(integration), sales);
    final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(strings = {"GI", "TRANSFER"})
    void postingFailureLogsVietnameseForBothIssueAndTransfer(String transaction) {
        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).code(transaction + "-1")
                .transaction(transaction).status(1).build();
        when(accounting.getInvAccountByHeader(context, 10L)).thenReturn(List.of());
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid);
        doThrow(failure).when(calculations).calculateDetails(context, transaction, 2, header, true);

        assertThatThrownBy(() -> service.post(context, header, 2, Set.of())).isSameAs(failure);

        ArgumentCaptor<LogSyncData> log = ArgumentCaptor.forClass(LogSyncData.class);
        verify(logs).saveLog(log.capture());
        assertThat(log.getValue().getMessageError()).contains("Số lượng dòng lô không hợp lệ")
                .doesNotContain("lot_transaction.validate");
        verifyNoInteractions(writer);
    }

    @Test
    void giDoChecksCurrentSourceBeforeStockAndRecordsUsageAfterTheFinalHeaderWrite() {
        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).code("GI-001").transaction("GI")
                .transType("GI-SO").status(1).build();
        GiDoReferenceService.DoIssuePlan plan = new GiDoReferenceService.DoIssuePlan(Map.of(), Map.of(),
                List.of(RefUsageSoDTO.builder().targetCode("GI-001").build()));
        when(sales.supportsDoReference(context, header)).thenReturn(true);
        when(sales.validateDoReferenceForPosting(context, header)).thenReturn(plan);
        when(accounting.getInvAccountByHeader(context, 10L)).thenReturn(List.of());
        when(calculations.calculateDetails(context, "GI", 2, header, true)).thenReturn(Map.of());
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.post(context, header, 2, Set.of());
            InOrder order = inOrder(sales, calculations, writer);
            order.verify(sales).validateDoReferenceForPosting(context, header);
            order.verify(calculations).calculateDetails(context, "GI", 2, header, true);
            order.verify(writer).post(context, header);
            order.verify(sales).recordApprovedDoUsage(context, plan);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void posBomTinhChiTietRoiGhiHeaderMotLanTruocFlushClear(boolean calculationOnly) {
        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).code("GR-1").transaction("GR").status(1).build();
        when(accounting.getInvAccountByHeader(context, 10L)).thenReturn(List.of());
        when(calculations.calculateDetails(context, "GR", 2, header, true)).thenAnswer(call -> {
            assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isTrue();
            return Map.of();
        });
        TransactionSynchronizationManager.initSynchronization();
        try {
            if (calculationOnly) {
                service.calculateOnlyForPos(context, header, 2, Set.of());
            } else {
                service.postForPos(context, header, 2, Set.of());
            }
            InOrder order = inOrder(calculations, ledger, writer, entityManager);
            order.verify(calculations).calculateDetails(context, "GR", 2, header, true);
            order.verify(ledger).recordApproved(context, header);
            order.verify(writer).post(context, header);
            order.verify(entityManager).flush();
            order.verify(entityManager).clear();
            verify(writer, times(1)).post(context, header);
            assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isNotEqualTo(Boolean.TRUE);
            verifyNoInteractions(integration);
            if (calculationOnly) {
                assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
            } else {
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
                verify(integration).syncErpGL(context, 10L, Set.of());
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void chungTuDaoGiaoQuyenGhiChoCancellationWriterKhongPostHeaderThem(boolean calculationOnly) {
        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).code("CANCEL-1").transaction("GR")
                .refType("DOCUMENT-CANCEL").status(1).build();
        DocumentHandler cancellation = mock(DocumentHandler.class);
        when(accounting.getInvAccountByHeader(context, 10L)).thenReturn(List.of());
        when(documents.get("GR")).thenReturn(cancellation);
        if (calculationOnly) {
            service.calculateOnlyForPos(context, header, 2, Set.of());
        } else {
            service.postForPos(context, header, 2, Set.of());
        }
        verify(cancellation).approved(context, List.of(header));
        verify(ledger).recordApproved(context, header);
        verifyNoInteractions(writer, calculations, integration);
        InOrder order = inOrder(entityManager);
        order.verify(entityManager).flush();
        order.verify(entityManager).clear();
        assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isNotEqualTo(Boolean.TRUE);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(bean);
        return provider;
    }
}
