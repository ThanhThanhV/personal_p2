package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync.SyncHandler;
import com.xdp.inv.handler.sync.SyncHandlerFactory;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import io.vertx.core.json.JsonObject;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static com.xdp.inv.utils.ValidateUtils.addMessage;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SyncTransactionService {

    final SyncHandlerFactory handlerFactory;
    final InvHeaderRepo invHeaderRepo;
    final LogSyncDataRepo logSyncDataRepo;
    final ObjectMapper objectMapper;
    final SharedGrHeaderAPI grHeaderAPI;

    public Object processSync(EventRequest<Map<String, Object>> record) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        JsonObject payload = new JsonObject(record.getPayload());

        InvHeaderDTO headerDTO = payload.getJsonObject("header").mapTo(InvHeaderDTO.class);
        TransactionType type = TransactionType.fromValue(headerDTO.getTransType());

        // ══════════════════════════════════════════════════
        // [B2] ROUTING: xác định handler xử lý
        // ══════════════════════════════════════════════════
        log.info("---> [B2] SyncTransactionService.processSync() | ROUTING");
        log.info("---> [B2] companyId={} headerCode={} transType={} syncAuto={}",
                context.getCompanyId(), headerDTO.getCode(), headerDTO.getTransType(), headerDTO.getSyncAuto());
        log.info("---> [B2] transDate={} transCode={} application={}",
                headerDTO.getTransDate(), headerDTO.getTransCode(), headerDTO.getApplication());
        log.info("---> [B2] transactions count={}", payload.getJsonArray("transactions") == null
                ? 0 : payload.getJsonArray("transactions").size());


        // Xu ly luu log
        Instant start = Instant.now();
        String method = "SyncTransactionService ---> processSync() ---> Type: " + type.getValue();
        LogSyncData logData = LogSyncData.of(context, headerDTO.getCode(), method, type.getValue(), ApplicationConstants.LogSyncDataStatus.INIT.name());

        Map<String, Object> result = new HashMap<>();
        boolean hasError = false;
        try {
            SyncHandler syncHandler = handlerFactory.getHandler(type);
            // GR-PO có thể đi thẳng qua handler.sync, không qua migration service.
            // Chặn trước khi GrSyncHandler copy header/tính tồn để duplicate không chạy sâu.
            if (type == TransactionType.GR_PO) {
                String application = ApplicationConstants.Application.scm_po_service.getValue();
                boolean exists = invHeaderRepo.findByCompanyIdAndApplicationAndCode(
                        context.getCompanyId(), application, headerDTO.getCode()).isPresent();
                if (exists) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.inv_header_validate_exists_code,
                            headerDTO.getCode());
                }
            }
            log.info("---> [B2] → gọi {}.processSync() ...", syncHandler.getClass().getSimpleName());
            result = syncHandler.processSync(context, headerDTO, payload.getJsonArray("transactions"));
            // Handler co the tra loi trong response ma khong nem exception.
            hasError = result == null || "error".equals(result.get("status"));
            if (type == TransactionType.GR_PO) {
                grHeaderAPI.updateInventorySync(context, headerDTO.getCode(), !hasError);
            }
            log.info("---> [B2] → processSync() DONE status={}", result != null ? result.get("status") : "null");

            if (result != null) {
                try {
                    logData.setMessageError(objectMapper.writeValueAsString(result));
                } catch (Exception e) {
                    logData.setMessageError("---> Serialize error: " + e.getMessage());
                }
            }

        } catch (Exception e) {
            hasError = true;
            log.error("---> [B2] → ERROR: {}", e.getMessage(), e);
            logData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logData.setMessageError(e.getMessage());
            logData.setStackTrace(ExceptionUtils.getStackTrace(e));
            if (result == null) {
                result = new HashMap<>();
            }
            addMessage(result, e.getMessage());
            if (type == TransactionType.GR_PO) {
                try {
                    grHeaderAPI.updateInventorySync(context, headerDTO.getCode(), false);
                } catch (Exception callbackError) {
                    log.error("GR-PO callback failed: companyId={} grCode={}",
                            context.getCompanyId(), headerDTO.getCode(), callbackError);
                    addMessage(result, callbackError.getMessage());
                }
            }
        } finally {
            Instant end = Instant.now();
            double elapsed = Duration.between(start, end).toMillis() / 1000.0;
            log.info("---> [B2] → TỔNG THỜI GIAN xử lý: {}s | hasError={}", elapsed, hasError);

            logData.setEndDate(end);
            logData.setTimeSync(elapsed);
            logData.setModifiedDate(end);
            logData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester()) ? "system" : context.getRequester()
            );

            if (!hasError) {
                logData.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            } else {
                logData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            }

            logSyncDataRepo.save(logData);
        }
        return result;
    }

    public Object processSyncErpGL(EventRequest<Map<String, Object>> record) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        JsonObject payload = new JsonObject(record.getPayload());

        String invHeaderCode = payload.getString("invHeaderCode");
        String erpGLCode = payload.getString("erpGLCode");
        Long erpGLId = payload.getLong("erpGLId");

        Instant start = Instant.now();
        String method = String.format("SyncTransactionService ---> processSyncErpGL() ---> InvHeaderCode: %s, ErpGLCode: %s", invHeaderCode, erpGLCode);
        LogSyncData log = LogSyncData.of(context, invHeaderCode, method, "SYNC_ERP_GL", ApplicationConstants.LogSyncDataStatus.INIT.name());

        Map<String, Object> result = new HashMap<>();
        boolean hasError = false;
        try {
            InvHeader invHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), invHeaderCode)
                    .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, invHeaderCode));

            invHeader.setInvoiceNo(erpGLCode);

            Map<String, Object> data = invHeader.getData() != null ? invHeader.getData() : new HashMap<>();
            data.put("erpGLId", erpGLId);
            data.put("erpGLCode", erpGLCode);
            invHeader.setData(data);

            invHeaderRepo.save(invHeader);
        } catch (Exception e) {
            hasError = true;
            log.setStatus(ApplicationConstants.STATUS_INACTIVE);
            log.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            log.setMessageError(e.getMessage());
            log.setStackTrace(ExceptionUtils.getStackTrace(e));

            // Add thong tin loi
            addMessage(result, e.getMessage());
        } finally {
            Instant end = Instant.now();

            log.setEndDate(end);
            log.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            log.setModifiedDate(end);
            log.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            if (!hasError) {
                log.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }

            logSyncDataRepo.save(log);
        }
        return result;
    }

}
