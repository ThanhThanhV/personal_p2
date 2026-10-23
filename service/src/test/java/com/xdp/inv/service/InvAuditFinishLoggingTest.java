package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.workflow.inv_audit.InvAuditWorkflowService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Loi commit phai luu log va tra nguyen exception cho controller.
 */
class InvAuditFinishLoggingTest {
    @Test
    void loiCommitVanLuuLogDocLapVaGiuNguyenNguyenNhan() {
        TransactionTemplate transaction = mock(TransactionTemplate.class);
        EntityManager em = mock(EntityManager.class);
        LogSyncDataService logger = spy(new LogSyncDataService(new ObjectMapper(), em));
        doReturn(logger).when(logger).getLogSyncDataService();
        doNothing().when(logger).saveLog(any());
        InvAuditWorkflowService service =
                new InvAuditWorkflowService(null, null, null, null, transaction, logger, null);
        DataIntegrityViolationException failure =
                new DataIntegrityViolationException("duplicate key inv_audit_detail_pkey");
        doThrow(failure).when(transaction).executeWithoutResult(any());
        assertThatThrownBy(() -> service.finish(RequestContext.of(137L, "test"), 1,
                WorkflowRequest.builder().rootId(10L).build())).isSameAs(failure);
        ArgumentCaptor<LogSyncData> captor = ArgumentCaptor.forClass(LogSyncData.class);
        verify(logger).saveLog(captor.capture());
        assertThat(captor.getValue().getState()).isEqualTo("ERROR");
        assertThat(captor.getValue().getCode()).isEqualTo("10");
        assertThat(captor.getValue().getType()).isEqualTo("AUDIT");
        assertThat(captor.getValue().getMessageError()).contains("inv_audit_detail_pkey");
        assertThat(captor.getValue().getStackTrace()).contains("DataIntegrityViolationException");
    }
}
