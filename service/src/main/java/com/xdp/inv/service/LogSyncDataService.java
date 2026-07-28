package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.LogSyncDataRecord;
import com.xdp.inv.model.LogSyncData;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.LogSyncDataStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class LogSyncDataService {

    private final ObjectMapper objectMapper;
    private final EntityManager entityManager;

    protected LogSyncDataService getLogSyncDataService() {
        return StaticContextAccessor.getBean(LogSyncDataService.class);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLog(LogSyncData log) {
        // Flush ngay trong transaction độc lập. Vì vậy log ERROR không bị mất
        // khi transaction nghiệp vụ bên ngoài rollback sau khi ném lại lỗi.
        // Transaction độc lập phải nhận cả log mới có Snowflake ID và log detached.
        // merge tránh lỗi "detached entity passed to persist" khi transaction ngoài bị suspend.
        entityManager.merge(log);
        entityManager.flush();
    }

    @Async
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLogAsync(LogSyncData log) {
        entityManager.merge(log);
        entityManager.flush();
    }

    public void logProcess(RequestContext context,
                           String code,
                           String method,
                           String type,
                           Runnable runnable,
                           boolean throwOnError
    ) {
        Instant start = Instant.now();

        LogSyncData logSyncData = LogSyncData.of(
                context,
                code,
                method,
                type,
                LogSyncDataStatus.INIT.name()
        );

        try {
            runnable.run();
            logSyncData.setState(LogSyncDataStatus.SUCCESS.name());
        } catch (Exception e) {
            logSyncData.setState(LogSyncDataStatus.ERROR.name());
            logSyncData.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            logSyncData.setMessageError(e.getMessage());
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));

            if (throwOnError) {
                throw new BusinessException(e.getMessage());
            }
        } finally {
            Instant end = Instant.now();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            // Goi qua async de tranh anh huong den luong chinh khi co loi xay ra
            getLogSyncDataService().saveLogAsync(logSyncData);
        }
    }

    public <H> LogSyncDataRecord<H> logProcess(RequestContext context,
                                               String code,
                                               String method,
                                               String type,
                                               Supplier<H> supplier,
                                               boolean throwOnError) {

        Instant start = Instant.now();
        LogSyncData logSyncData = LogSyncData.of(context, code, method, type, LogSyncDataStatus.INIT.name());

        H result = null;
        boolean hasError = false;

        try {
            result = supplier.get();

            if (result != null) {
                try {
                    logSyncData.setMessageError(objectMapper.writeValueAsString(result));
                } catch (Exception e) {
                    logSyncData.setMessageError("---> Serialize error: " + e.getMessage());
                }
            }

        } catch (Exception e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            logSyncData.setState(LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(e.getMessage());
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));

            if (throwOnError) throw e;
        } finally {
            Instant end = Instant.now();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            if (!hasError) {
                logSyncData.setState(LogSyncDataStatus.SUCCESS.name());
            }

            // Đi qua Spring proxy để REQUIRES_NEW thực sự được áp dụng.
            getLogSyncDataService().saveLog(logSyncData);
        }

        return new LogSyncDataRecord<>(result, logSyncData);
    }

    public LogSyncDataRecord<Void> logProcessVoid(RequestContext context,
                                                  String code,
                                                  String method,
                                                  String type,
                                                  Runnable runnable,
                                                  boolean throwOnError) {
        return logProcess(context, code, method, type, () -> {
            runnable.run();
            return null;
        }, throwOnError);
    }

}
