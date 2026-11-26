package com.xdp.inv.service;

import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;

import javax.sql.DataSource;
import java.util.Set;

import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GrPoRefProgressTest {
    final InvTransactionCustomRepo jdbc = mock(InvTransactionCustomRepo.class);
    final SharedGrHeaderAPI po = mock(SharedGrHeaderAPI.class);
    final LogSyncDataService logs = mock(LogSyncDataService.class);
    final GrPoRefService service = new GrPoRefService(po, mock(SharedGrTransactionAPI.class),
            mock(SharedRefUsagePoAPI.class), jdbc, mock(DataSource.class), logs, mock(LogSyncDataRepo.class));
    final RequestContext context = RequestContext.of(137L, "tester");

    boolean committed;
    boolean unchangedVersion;

    @BeforeEach
    void setup() {
        when(jdbc.grPoProgressVersions(any(), anyList())).thenAnswer(call -> Map.of(
                1L, committed && !unchangedVersion ? 1L : 0L,
                2L, committed && !unchangedVersion ? 1L : 0L));

    }

    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void withoutTransactionThereIsNoCallback() {
        service.registerProgress(context, List.of(1L));
        verifyNoInteractions(jdbc, po);
    }

    @Test
    void callbacksAreAfterCommitAndDeduplicatedAcrossWriterSnapshots() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList()))
                .thenReturn(Set.of("GR-1"), Set.of("GR-1", "GR-2"));
        service.registerProgress(context, List.of(1L));
        service.registerProgress(context, List.of(1L, 2L));
        assertEquals(1, TransactionSynchronizationManager.getSynchronizations().size());
        verifyNoInteractions(po);
        commit();
        verify(po, times(1)).updateInventorySync(context, "GR-1", false);
        verify(po, times(1)).updateInventorySync(context, "GR-2", false);
    }

    @Test
    void rollbackNeverPublishesProgressForUncommittedDrafts() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-1"));
        service.registerProgress(context, List.of(1L));
        TransactionSynchronizationManager.getSynchronizations().getFirst()
                .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        verifyNoInteractions(po);
    }

    @Test
    void callbackFailureIsDurableAndDoesNotPreventOtherSources() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-1", "GR-2"));
        doThrow(new IllegalStateException("PO unavailable")).when(po).updateInventorySync(context, "GR-1", false);
        service.registerProgress(context, List.of(1L));
        assertDoesNotThrow(() -> commit());
        verify(po).updateInventorySync(context, "GR-2", false);
        verify(logs).saveLog(argThat(entry -> entry.getCompanyId().equals(137L)
                && "GR-1".equals(entry.getCode()) && "ERROR".equals(entry.getState())));
    }

    @Test
    void logFailureAfterCommitCannotMakeReceiptAppearRolledBack() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-1"));
        doThrow(new IllegalStateException("PO unavailable")).when(po).updateInventorySync(context, "GR-1", false);
        doThrow(new IllegalStateException("log unavailable")).when(logs).saveLog(any());
        service.registerProgress(context, List.of(1L));
        assertDoesNotThrow(() -> commit());
    }

    @Test
    void previewCaptureWithoutWriterMutationMustNotCloseGrOrFm() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-1"));
        service.captureProgress(context, List.of(1L));
        commit();
        verifyNoInteractions(po);
    }

    @Test
    void removingAllLinesStillRefreshesTheCapturedOldSourceAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-OLD"), Set.of());
        service.captureProgress(context, List.of(1L));
        service.registerProgress(context, List.of(1L));
        commit();
        verify(po).updateInventorySync(context, "GR-OLD", false);
    }

    @Test
    void writingAnotherHeaderDoesNotPublishAReadOnlyPreviewSource() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("PREVIEW"),
                Set.of("CHANGED"));
        service.captureProgress(context, List.of(1L));
        service.registerProgress(context, List.of(2L));
        commit();
        verify(po, never()).updateInventorySync(context, "PREVIEW", false);
        verify(po).updateInventorySync(context, "CHANGED", false);
    }

    @Test
    void jdbcSavepointPreviewWithUnchangedCommittedVersionMustNotPublish() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-1"));
        service.captureProgress(context, List.of(1L));
        service.registerProgress(context, List.of(1L));
        unchangedVersion = true;
        commit();
        verifyNoInteractions(po);
    }

    @Test
    void callbackUsesCurrentWriterActorInsteadOfPreviousHeaderAudit() {
        TransactionSynchronizationManager.initSynchronization();
        when(jdbc.grPoProgressSources(any(), anyList())).thenReturn(Set.of("GR-1"));
        RequestContext previousActor = RequestContext.of(137L, "previous-user");
        service.captureProgress(previousActor, List.of(1L));
        service.registerProgress(context, List.of(1L));
        commit();
        verify(po).updateInventorySync(context, "GR-1", false);
        verify(po, never()).updateInventorySync(previousActor, "GR-1", false);
    }

    private void commit() {
        committed = true;
        TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
    }
}
