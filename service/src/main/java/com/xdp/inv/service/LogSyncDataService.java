package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.LogSyncDataRecord;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.LogSyncDataStatus;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class LogSyncDataService {

    private final LogSyncDataRepo logSyncDataRepo;
    private final ObjectMapper objectMapper;

    protected LogSyncDataService getLogSyncDataService() {
        return StaticContextAccessor.getBean(LogSyncDataService.class);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLog(LogSyncData log) {
        logSyncDataRepo.save(log);
    }

    @Async
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLogAsync(LogSyncData log) {
        logSyncDataRepo.save(log);
    }

    public void logProcess(RequestContext context,
                           String code,
                           String method,
                           String type,
                           Runnable runnable,
                           boolean throwOnError
    ) {
        Date start = new Date();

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
            Date end = new Date();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync((end.getTime() - start.getTime()) / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(context.getRequester());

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

        Date start = new Date();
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
            Date end = new Date();
            logSyncData.setEndDate(end);
            logSyncData.setTimeSync((end.getTime() - start.getTime()) / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(context.getRequester());

            if (!hasError) {
                logSyncData.setState(LogSyncDataStatus.SUCCESS.name());
            }

            saveLog(logSyncData);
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
