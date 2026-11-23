package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync.SyncHandler;
import com.xdp.inv.handler.sync.SyncHandlerFactory;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.external.ExecuteCrmMdService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.crm.VendorDTO;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
    final InvHeaderWriter headerWriter;
    final TransactionTemplate transactionTemplate;
    @Autowired
    ExecuteCrmMdService executeCrmMdService;

    public Object processSync(EventRequest<Map<String, Object>> record) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        JsonObject payload = new JsonObject(record.getPayload());

        JsonObject sourceHeader = payload.getJsonObject("header");
        String sourceCode = sourceHeader == null ? null : sourceHeader.getString("code");
        String sourceType = sourceHeader == null ? null : sourceHeader.getString("transType");
        boolean isGrPo = TransactionType.GR_PO.getValue().equals(sourceType);

        // Xu ly luu log
        Instant start = Instant.now();
        String method = "SyncTransactionService ---> processSync() ---> Type: " + sourceType;
        LogSyncData logData = LogSyncData.of(context, sourceCode, method, sourceType, ApplicationConstants.LogSyncDataStatus.INIT.name());

        Map<String, Object> result = new HashMap<>();
        boolean hasError = false;
        try {
            if (sourceHeader == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
            // Loi map DTO cung phai bao PO chua sync khi van nhan dien duoc ma GR.
            InvHeaderDTO headerDTO = sourceHeader.mapTo(InvHeaderDTO.class);
            TransactionType type = TransactionType.fromValue(headerDTO.getTransType());
            if (isGrPo) {
                resolveGrPoVendor(context, sourceHeader, headerDTO);
            }
            // DO bán hàng phải được Kho chọn tham chiếu và gửi duyệt tại Inventory.
            // Odoo/SI và xuất trả mua hàng giữ tuyến tích hợp hiện hữu.
            boolean odoo = TransactionType.ODOO.getValue().equals(headerDTO.getTransaction())
                    || type == TransactionType.ODOO || type == TransactionType.SI;
            if (!odoo && (type == TransactionType.GI_SO
                    || (ApplicationConstants.Application.scm_so_service.getValue().equals(headerDTO.getApplication())
                    && type != TransactionType.GI_RET))) {
                throw new BusinessException(ApplicationConstants.ValidationCode.gi_so_sync_blocked, sourceCode);
            }
            log.info("---> [B2] SyncTransactionService.processSync() | ROUTING");
            log.info("---> [B2] companyId={} headerCode={} transType={} syncAuto={}",
                    context.getCompanyId(), sourceCode, sourceType, headerDTO.getSyncAuto());
            log.info("---> [B2] transDate={} transCode={} application={}",
                    headerDTO.getTransDate(), headerDTO.getTransCode(), headerDTO.getApplication());
            log.info("---> [B2] transactions count={}", payload.getJsonArray("transactions") == null
                    ? 0 : payload.getJsonArray("transactions").size());
            SyncHandler syncHandler = handlerFactory.getHandler(type);
            log.info("---> [B2] → gọi {}.processSync() ...", syncHandler.getClass().getSimpleName());
            result = syncHandler.processSync(context, headerDTO, payload.getJsonArray("transactions"));
            // Handler co the tra loi trong response ma khong nem exception.
            hasError = result == null || "error".equals(result.get("status"));
            if (isGrPo) {
                // Handler da commit truoc khi tra ve; nhap/pending chua phai dong bo hoan tat.
                grHeaderAPI.updateInventorySync(context, sourceCode,
                        !hasError && ApplicationConstants.STATUS_APPROVED.equals(headerDTO.getStatus()));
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
            if (isGrPo && sourceCode != null && !sourceCode.isBlank()) {
                try {
                    grHeaderAPI.updateInventorySync(context, sourceCode, false);
                } catch (Exception callbackError) {
                    log.error("GR-PO callback failed: companyId={} grCode={}",
                            context.getCompanyId(), sourceCode, callbackError);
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

            // Log DB can ma va loai; payload thieu dinh danh chi duoc ghi application log.
            if (sourceCode != null && !sourceCode.isBlank() && sourceType != null && !sourceType.isBlank()) {
                logSyncDataRepo.save(logData);
            }
        }
        return result;
    }

    private void resolveGrPoVendor(RequestContext context, JsonObject source, InvHeaderDTO header) {
        String vendorCode = source.getString("vendorCode");
        if (header.getVendorId() != null || vendorCode == null || vendorCode.isBlank()) {
            return;
        }
        // A retry must keep the existing receipt and must not depend on a fresh MD lookup.
        if (header.getCode() != null && invHeaderRepo.findByCompanyIdAndCode(
                context.getCompanyId(), header.getCode()).isPresent()) {
            return;
        }
        vendorCode = vendorCode.trim();
        VendorDTO vendor = executeCrmMdService.getVendorByMap(context, Set.of(vendorCode)).get(vendorCode);
        if (vendor == null || vendor.getId() == null
                || (vendor.getCompanyId() != null && !Objects.equals(vendor.getCompanyId(), context.getCompanyId()))) {
            return;
        }
        header.setVendorId(vendor.getId());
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
            transactionTemplate.execute(status -> {
                InvHeader invHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), invHeaderCode)
                        .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, invHeaderCode));
                headerWriter.snapshot(invHeader);
                if (Objects.equals(invHeader.getInvoiceNo(), erpGLCode)
                        && invHeader.getData() != null
                        && Objects.equals(invHeader.getData().get("erpGLCode"), erpGLCode)
                        && Objects.equals(String.valueOf(invHeader.getData().get("erpGLId")), String.valueOf(erpGLId))) {
                    return null;
                }
                invHeader.setInvoiceNo(erpGLCode);

                Map<String, Object> data = invHeader.getData() != null ? invHeader.getData() : new HashMap<>();
                data.put("erpGLId", erpGLId);
                data.put("erpGLCode", erpGLCode);
                invHeader.setData(data);

                headerWriter.update(context, invHeader);
                return null;
            });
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
