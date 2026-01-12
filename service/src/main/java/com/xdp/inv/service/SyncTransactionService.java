package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync.SyncHandler;
import com.xdp.inv.handler.sync.SyncHandlerFactory;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import io.vertx.core.json.JsonObject;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static com.xdp.inv.utils.ValidateUtils.addMessage;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SyncTransactionService {

    final SyncHandlerFactory handlerFactory;
    final LogSyncDataRepo logSyncDataRepo;
    final ObjectMapper objectMapper;

    public Object processSync(EventRequest<Map<String, Object>> record) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        JsonObject payload = new JsonObject(record.getPayload());

        InvHeaderDTO headerDTO = payload.getJsonObject("header").mapTo(InvHeaderDTO.class);
        TransactionType type = TransactionType.fromValue(headerDTO.getTransType());
        SyncHandler syncHandler = handlerFactory.getHandler(type);

        // Xu ly luu log
        Date start = new Date();
        String method = "SyncTransactionService ---> processSync() ---> Type: " + type.getValue();
        LogSyncData log = LogSyncData.of(context, headerDTO.getCode(), method, type.getValue(), ApplicationConstants.LogSyncDataStatus.INIT.name());

        Map<String, Object> result = new HashMap<>();
        boolean hasError = false;
        try {
            result = syncHandler.processSync(context, headerDTO, payload.getJsonArray("transactions"));

            if (result != null) {
                try {
                    log.setMessageError(objectMapper.writeValueAsString(result));
                } catch (Exception e) {
                    log.setMessageError("---> Serialize error: " + e.getMessage());
                }
            }

        } catch (Exception e) {
            hasError = true;
            log.setStatus(ApplicationConstants.STATUS_INACTIVE);
            log.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            log.setMessageError(e.getMessage());
            log.setStackTrace(ExceptionUtils.getStackTrace(e));

            // Add thong tin loi
            addMessage(result, e.getMessage());
        } finally {
            Date end = new Date();
            log.setEndDate(end);
            log.setTimeSync((end.getTime() - start.getTime()) / 1000.0);
            log.setModifiedDate(end);
            log.setUpdateBy(context.getRequester());

            if (!hasError) {
                log.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }

            logSyncDataRepo.save(log);
        }
        return result;
    }

}
