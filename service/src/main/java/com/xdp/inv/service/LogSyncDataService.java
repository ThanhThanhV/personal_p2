package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.LogSyncDataRecord;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.inv.utils.ApplicationConstants.LogSyncDataStatus;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class LogSyncDataService {

    private final LogSyncDataRepo logSyncDataRepo;
    private final ObjectMapper objectMapper;

    public <H> LogSyncDataRecord<H> logProcess(RequestContext context,
                                               String headerCode,
                                               String method,
                                               String type,
                                               Supplier<H> supplier,
                                               boolean throwOnError) {

        Date start = new Date();
        LogSyncData log = LogSyncData.of(context, headerCode, method, type, LogSyncDataStatus.INIT.name());

        H result = null;

        try {
            result = supplier.get();

            if (result != null) {
                try {
                    log.setMessageError(objectMapper.writeValueAsString(result));
                } catch (Exception e) {
                    log.setMessageError("---> Serialize error: " + e.getMessage());
                }
            }

        } catch (Exception e) {
            log.setType(LogSyncDataStatus.ERROR.name());
            log.setMessageError(e.getMessage());
            log.setStackTrace(ExceptionUtils.getStackTrace(e));

            if (throwOnError) throw e;
        } finally {
            Date end = new Date();
            log.setEndDate(end);
            log.setTimeSync((end.getTime() - start.getTime()) / 1000.0);
            log.setModifiedDate(end);
            log.setUpdateBy(context.getRequester());
            log.setType(LogSyncDataStatus.SUCCESS.name());

            logSyncDataRepo.save(log);
        }

        return new LogSyncDataRecord<>(result, log);
    }

    public LogSyncDataRecord<Void> logProcessVoid(RequestContext context,
                                                  String headerCode,
                                                  String method,
                                                  String type,
                                                  Runnable runnable,
                                                  boolean throwOnError) {
        return logProcess(context, headerCode, method, type, () -> {
            runnable.run();
            return null;
        }, throwOnError);
    }

}
