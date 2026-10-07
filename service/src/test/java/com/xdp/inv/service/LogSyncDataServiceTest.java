package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.LogSyncData;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LogSyncDataServiceTest {

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private LogSyncDataService service;

    @Test
    void saveLogPhaiFlushNgayTrongTransactionDocLap() throws Exception {
        LogSyncData log = LogSyncData.builder().id(1L).isNew(false).build();

        service.saveLog(log);

        verify(entityManager).merge(log);
        verify(entityManager).flush();

        Method method = LogSyncDataService.class.getMethod("saveLog", LogSyncData.class);
        Transactional transactional = method.getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }

    @Test
    void saveLogMoiCoSnowflakeIdVaVersionNullPhaiPersistThayViMerge() {
        LogSyncData log = LogSyncData.builder()
                .id(1L)
                .isNew(true)
                .build();

        assertThat(log.getVersion()).isNull();
        service.saveLog(log);

        verify(entityManager).persist(log);
        verify(entityManager).flush();
    }

    @Test
    void nghiepVuDuyetLoiVanFlushLogErrorVaNemLaiExceptionGoc() {
        LogSyncDataService testService = new LogSyncDataService(
                objectMapper,
                entityManager
        ) {
            @Override
            protected LogSyncDataService getLogSyncDataService() {
                return this;
            }
        };
        IllegalStateException approvalError = new IllegalStateException(
                "Không đủ tồn để duyệt"
        );

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> testService.logProcessVoid(
                        RequestContext.of(1L, "approver"),
                        "10001",
                        "WmsRequestService.finishRequest() ---> Status: 1",
                        "WMS_REQUEST",
                        () -> {
                            throw approvalError;
                        },
                        true
                )
        );

        assertSame(approvalError, thrown);

        ArgumentCaptor<LogSyncData> logCaptor = ArgumentCaptor.forClass(
                LogSyncData.class
        );
        verify(entityManager).persist(logCaptor.capture());
        verify(entityManager).flush();

        LogSyncData errorLog = logCaptor.getValue();
        assertThat(errorLog.getState()).isEqualTo(
                ApplicationConstants.LogSyncDataStatus.ERROR.name()
        );
        assertThat(errorLog.getStatus()).isEqualTo(
                ApplicationConstants.ENTITY_INACTIVE
        );
        assertThat(errorLog.getMessageError()).isEqualTo(
                approvalError.getMessage()
        );
        assertThat(errorLog.getStackTrace()).contains(
                IllegalStateException.class.getName()
        );
        assertThat(errorLog.getEndDate()).isNotNull();
        assertThat(errorLog.getTimeSync()).isNotNull();
    }

}
