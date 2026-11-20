package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.LogSyncData;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import com.xdp.inv.service.workflow.support.RequestContextScope;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class LogSyncDataServiceTest {

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private LogSyncDataService service;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void inheritedUpdateCallbackReceivesLogAuditThroughFlushAndRestoresTheCallingThread(boolean async) {
        Instant created = Instant.parse("2026-11-20T01:00:00Z");
        Instant completed = created.plusSeconds(5);
        LogSyncData log = LogSyncData.builder().id(1L).companyId(137L).isNew(false)
                .createBy("creator").createDate(created).updateBy("updater").modifiedDate(completed).build();
        RequestContext stale = RequestContext.builder().companyId(999L).requester("other-user")
                .requestTime(created.minusSeconds(10)).build();
        doAnswer(call -> {
            // Gọi callback thật của PersistableEntity, đúng thời điểm flush trong transaction log.
            ReflectionTestUtils.invokeMethod(log, "updateDate");
            return null;
        }).when(entityManager).flush();

        try (RequestContextScope ignored = RequestContextScope.open(stale)) {
            if (async) {
                service.saveLogAsync(log);
            } else {
                service.saveLog(log);
            }
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(999L);
            assertThat(RequestContext.current().getRequester()).isEqualTo("other-user");
            assertThat(RequestContext.current().getRequestTime()).isEqualTo(stale.getRequestTime());
        }
        assertThat(log.getCreateBy()).isEqualTo("creator");
        assertThat(log.getCreateDate()).isEqualTo(created);
        assertThat(log.getUpdateBy()).isEqualTo("updater");
        assertThat(log.getModifiedDate()).isEqualTo(completed);
        verify(entityManager).merge(log);
    }

    @Test
    void missingAuditIsCompletedBeforePersistWithoutDependingOnThreadLocal() {
        LogSyncData log = LogSyncData.builder().id(1L).companyId(137L).isNew(true).build();

        service.saveLogAsync(log);

        assertThat(log.getCreateBy()).isEqualTo("system");
        assertThat(log.getUpdateBy()).isEqualTo("system");
        assertThat(log.getCreateDate()).isNotNull();
        assertThat(log.getModifiedDate()).isNotNull();
        verify(entityManager).persist(log);
    }

    @Test
    void failedFlushStillRestoresCallerAuditContext() {
        RequestContext caller = RequestContext.builder().companyId(999L).requester("caller")
                .requestTime(Instant.parse("2026-11-20T01:00:00Z")).build();
        LogSyncData log = LogSyncData.builder().id(1L).companyId(137L).isNew(true).updateBy("log-user").build();
        doThrow(new IllegalStateException("flush failed")).when(entityManager).flush();

        try (RequestContextScope ignored = RequestContextScope.open(caller)) {
            assertThrows(IllegalStateException.class, () -> service.saveLog(log));
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(999L);
            assertThat(RequestContext.current().getRequester()).isEqualTo("caller");
            assertThat(RequestContext.current().getRequestTime()).isEqualTo(caller.getRequestTime());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void logsVietnameseAndPreservesTheOriginalBusinessCodeWithoutRequestLocale(boolean async) {
        LogSyncDataService testService = new LogSyncDataService(objectMapper, entityManager) {
            @Override
            protected LogSyncDataService getLogSyncDataService() {
                return this;
            }
        };
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid);
        Locale previous = LocaleContextHolder.getLocale();
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        try {
            BusinessException thrown = assertThrows(BusinessException.class, () -> {
                if (async) {
                    testService.logProcess(RequestContext.of(137L, "tester"), "TRANSFER-1", "approve", "TRANSFER",
                            (Runnable) () -> { throw failure; }, true);
                } else {
                    testService.logProcessVoid(RequestContext.of(137L, "tester"), "GI-1", "approve", "GI",
                            () -> { throw failure; }, true);
                }
            });
            assertSame(failure, thrown);
            assertThat(thrown.getCode()).isEqualTo("4207");
            ArgumentCaptor<LogSyncData> captured = ArgumentCaptor.forClass(LogSyncData.class);
            verify(entityManager).persist(captured.capture());
            assertThat(captured.getValue().getMessageError()).contains("Số lượng dòng lô không hợp lệ",
                    "điều chỉnh giá", "bằng 0").doesNotContain("lot_transaction.validate");
            assertThat(captured.getValue().getStackTrace()).contains(BusinessException.class.getName());
        } finally {
            LocaleContextHolder.setLocale(previous);
        }
    }

    @Test
    void resolvesWrappedBusinessErrorsWithTheirArguments() {
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_transfer_pair, 77L);
        String message = LogSyncDataService.errorMessage(new IllegalStateException("callback", failure));
        assertThat(message).contains("Giao dịch kho 77", "cặp lô").doesNotContain("{0}", "lot_transaction.");
    }

    @Test
    void quantityCodeRecoversVietnameseEvenWhenValidationAlreadyRenderedEnglish() {
        BusinessException failure = new BusinessException("4207", "Invalid lot movement quantity");
        assertThat(LogSyncDataService.errorMessage(failure)).contains("Số lượng dòng lô không hợp lệ");
    }

    @Test
    void directAsyncSaveAlsoResolvesKnownMessageKeys() {
        LogSyncData log = LogSyncData.builder().id(1L).isNew(true)
                .state(ApplicationConstants.LogSyncDataStatus.ERROR.name())
                .messageError(ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid.getMsg())
                .build();
        service.saveLogAsync(log);
        assertThat(log.getMessageError()).contains("Số lượng dòng lô không hợp lệ");
        verify(entityManager).persist(log);
    }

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
