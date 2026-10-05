package com.xdp.inv.service;

import com.xdp.inv.model.LogSyncData;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Loi commit phai luu log va tra nguyen exception cho controller. */
class InvAuditFinishLoggingTest {
    @Test
    void loiCommitVanLuuLogDocLapVaGiuNguyenNguyenNhan() {
        TransactionTemplate transaction = mock(TransactionTemplate.class);
        EntityManager em = mock(EntityManager.class);
        LogSyncDataService logger = spy(new LogSyncDataService(new com.fasterxml.jackson.databind.ObjectMapper(), em));
        doReturn(logger).when(logger).getLogSyncDataService();
        doNothing().when(logger).saveLog(any());
        InvAuditService service = mock(InvAuditService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "transactionTemplate", transaction);
        ReflectionTestUtils.setField(service, "logSyncDataService", logger);
        DataIntegrityViolationException failure = new DataIntegrityViolationException("duplicate key inv_audit_detail_pkey");
        doThrow(failure).when(transaction).executeWithoutResult(any());
        assertThatThrownBy(() -> service.finishRequest(RequestContext.of(137L, "test"), 1,
                WorkflowRequest.builder().rootId(10L).build())).isSameAs(failure);
        var captor = org.mockito.ArgumentCaptor.forClass(LogSyncData.class);
        verify(logger).saveLog(captor.capture());
        assertThat(captor.getValue().getState()).isEqualTo("ERROR");
        assertThat(captor.getValue().getCode()).isEqualTo("10");
        assertThat(captor.getValue().getType()).isEqualTo("AUDIT");
        assertThat(captor.getValue().getMessageError()).contains("inv_audit_detail_pkey");
        assertThat(captor.getValue().getStackTrace()).contains("DataIntegrityViolationException");
    }
}
