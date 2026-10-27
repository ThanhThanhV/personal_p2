package com.xdp.inv.service.header.execution;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvHeaderExecutionServiceTest {
    final InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
    final InvHeaderPostingService posting = mock(InvHeaderPostingService.class);
    final InvHeaderWriter writer = mock(InvHeaderWriter.class);
    final WmsTaskService tasks = mock(WmsTaskService.class);
    final WmsConfigService configuration = mock(WmsConfigService.class);
    final InvHeaderWorkflowLockService locks = mock(InvHeaderWorkflowLockService.class);
    final TransactionTemplate transactions = mock(TransactionTemplate.class);
    final InvHeaderExecutionService service = new InvHeaderExecutionService(documents, posting, writer,
            locks, transactions, provider(tasks), provider(configuration), null);
    final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void transferV2ChiGhiSoKhiExecutionDuVaRetryKhongGhiLanHai(boolean completed) {
        InvHeader header = InvHeader.builder().id(10L).companyId(137L).code("TRANSFER-1")
                .transaction("TRANSFER").status(1).build();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        when(documents.findById(context, 10L)).thenReturn(header);
        when(tasks.isTransferCompletedForTrn(context, "TRANSFER-1")).thenReturn(completed);
        if (completed) {
            InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).transaction("TRANSFER").status(1)
                    .data(new LinkedHashMap<>(header.getData())).build();
            when(documents.getById(context, 10L)).thenReturn(dto);
            LockPlan plan = new LockPlan(10L, List.of("shared-header-stock"), true, false);
            when(locks.plan(context, 1, 10L)).thenReturn(plan);
            when(locks.execute(eq(plan), any()))
                    .thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
            when(transactions.execute(any())).thenAnswer(call ->
                    call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
            doAnswer(call -> {
                assertThat(dto.getData()).containsEntry(InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY,
                        InvHeader.WMS_TRANSFER_POSTED);
                header.setData(new LinkedHashMap<>(dto.getData()));
                return null;
            }).when(posting).post(context, dto, 2);
            assertThat(service.postReleasedTransferIfReady(context, 10L)).isTrue();
            assertThat(service.postReleasedTransferIfReady(context, 10L)).isTrue();
            verify(posting, times(1)).post(context, dto, 2);
            verify(locks).validateLockedSnapshot(context, plan);
            verify(locks, times(1)).plan(context, 1, 10L);
        } else {
            assertThat(service.postReleasedTransferIfReady(context, 10L)).isFalse();
            verifyNoInteractions(posting, locks, transactions);
        }
        // Lần ghi cuối thuộc posting service, execution không ghi header thêm một lần nữa.
        verifyNoInteractions(writer);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void giSauPickingDungChungKhoaWorkflowVaKhongGhiSoLap(boolean completed) {
        InvHeader header = InvHeader.builder().id(10L).companyId(137L).code("GI-1")
                .transaction("GI").status(1).build();
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        when(documents.findById(context, 10L)).thenReturn(header);
        when(tasks.isPickingCompletedForGi(context, "GI-1")).thenReturn(completed);
        LockPlan plan = new LockPlan(10L, List.of("header", "site", "warehouse", "lot"), false, false);
        when(locks.plan(context, 1, 10L)).thenReturn(plan);
        when(locks.execute(eq(plan), any())).thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
        when(transactions.execute(any())).thenAnswer(call ->
                call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
        if (completed) {
            InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).transaction("GI").status(1)
                    .data(new LinkedHashMap<>(header.getData())).build();
            when(documents.getById(context, 10L)).thenReturn(dto);
            doAnswer(call -> {
                assertThat(RequestContext.current().getRequester()).isEqualTo(context.getRequester());
                header.setData(new LinkedHashMap<>(dto.getData()));
                return null;
            }).when(posting).post(context, dto, 2);
            assertThat(service.postReleasedGoodsIssueIfReady(context, 10L)).isTrue();
            assertThat(service.postReleasedGoodsIssueIfReady(context, 10L)).isTrue();
            verify(posting, times(1)).post(context, dto, 2);
            verify(locks, times(1)).plan(context, 1, 10L);
        } else {
            assertThat(service.postReleasedGoodsIssueIfReady(context, 10L)).isFalse();
            verifyNoInteractions(posting);
        }
        verify(locks).validateLockedSnapshot(context, plan);
        verifyNoInteractions(writer);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void releaseGiMotLanVaCallbackLapKhongGhiLai(boolean posted) {
        InvHeader header = InvHeader.builder().id(10L).companyId(137L).code("GI-1").transaction("GI").status(2).build();
        when(documents.findById(context, 10L)).thenReturn(header);
        context.setRequestTime(Instant.parse("2026-10-23T01:00:00Z"));
        service.releaseGoodsIssueForPicking(context, 10L);
        assertThat(header.getStatus()).isEqualTo(1);
        assertThat(header.isReleasedGoodsIssue()).isTrue();
        assertThat(header.getUpdateBy()).isEqualTo("tester");
        assertThat(header.getModifiedDate()).isEqualTo(context.getRequestTime());
        if (posted) {
            header.markWmsGiExecutionState(InvHeader.WMS_GI_POSTED);
        }
        service.releaseGoodsIssueForPicking(context, 10L);
        verify(writer, times(1)).update(context, header);
        verifyNoInteractions(posting, tasks);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void releaseTransferMotLanVaChiTaoTaskSauCommit(boolean autoCreate) {
        InvHeader header =
                InvHeader.builder().id(10L).companyId(137L).code("TRN-1").transaction("TRANSFER").status(2).build();
        when(writer.update(context, header)).thenReturn(header);
        when(configuration.getWmsConfig(eq(context), any(), isNull()))
                .thenReturn(
                        TenantWmsConfig.builder().transferCreationMode(autoCreate ? "AUTO_CREATE" : "MANUAL").build());
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.releaseTransferForExecution(context, header);
            service.releaseTransferForExecution(context, header);
            assertThat(header.getStatus()).isEqualTo(1);
            assertThat(header.isReleasedTransfer()).isTrue();
            verify(writer, times(1)).update(context, header);
            verifyNoInteractions(tasks, posting);
            if (autoCreate) {
                when(documents.findById(context, 10L)).thenReturn(header);
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
                verify(tasks).generateTransferTask(context, "TRN-1");
                verify(writer, times(1)).update(context, header);
            } else {
                assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(bean);
        return provider;
    }
}
