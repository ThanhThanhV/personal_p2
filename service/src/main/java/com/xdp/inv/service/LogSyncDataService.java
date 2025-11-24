package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class LogSyncDataService {

    private final LogSyncDataRepo logSyncDataRepo;
    private final ObjectMapper objectMapper;

    public <T> LogSyncData logProcess(RequestContext context,
                                      String headerCode, String method, String type,
                                      Supplier<T> supplier) {
        Date start = new Date();
        LogSyncData log = LogSyncData.of(context, headerCode, method, type);
        
        try {
            T result = supplier.get();

            if (ObjectUtils.isNotEmpty(result)) {
                try {
                    log.setMessageError(objectMapper.writeValueAsString(result));
                } catch (Exception e) {
                    log.setMessageError("---> Serialize error: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            log.setType("ERROR");
            log.setMessageError(e.getMessage());
            log.setStackTrace(ExceptionUtils.getStackTrace(e));
        } finally {
            Date end = new Date();
            log.setEndDate(end);
            log.setTimeSync((end.getTime() - start.getTime()) / 1000.0);
            log.setModifiedDate(end);
            log.setUpdateBy(context.getRequester());

            logSyncDataRepo.save(log);
        }

        return log;
    }

    public LogSyncData logProcessVoid(RequestContext context,
                                      String headerCode, String method, String type,
                                      Runnable runnable) {
        return logProcess(context, headerCode, method, type, () -> {
            runnable.run();
            return null;
        });
    }

}

