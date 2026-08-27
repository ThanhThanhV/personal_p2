package com.xdp.inv.integration;


import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.dto.ErpGL;
import com.xdp.inv.integration.dto.GlTransHeaderDTO;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.SiteService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
//GeneralLedger
@Slf4j
public class IntegrationService {

    @Autowired
    InvAccountingService invAccountingService;

    @Autowired
    CoElementService coElementService;

    @Autowired
    SiteService siteService;

    @Autowired
    AccountUsageValidator accountUsageValidator;

    @Autowired
    EventPublish eventPublish;

    @Value("${nspace.service.erp.gl.sync.topic:erp-accounting-service-v2}")
    String erpTopic;

    @Value("${nspace.service.erp.gl.sync.event:CREATE_GL_SCM}")
    String event;

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncErpGL(RequestContext context, Long header) {
        syncErpGL(context, header, null);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncErpGL(RequestContext context, Long header, Set<String> postableAccountCodes) {
        try {
            getTenantManager().setCurrentTenant(context.getCompanyId().toString());
            InvHeader invHeader = getInvHeaderService().findById(context, header);
            if (!invHeader.getStatus().equals(ApplicationConstants.STATUS_APPROVED)) {
                throw new BusinessException("Phiếu kho #" + invHeader.getCode() + " chưa được duyệt, không thể đồng bộ sang GL");
            }

            /*boolean hasPrice = siteService.hasManagePrice(context, invHeader.getSiteCode());
            if (!hasPrice) {
                log.error("---> IntegrationService.syncErpGL() ---> (I) ---> hasPrice: false");
                return;
            }*/

            // Loai dieu chuyen thi khong day sang
            String transfer = ApplicationConstants.TransactionType.TRN.name();

            if (transfer.equalsIgnoreCase(invHeader.getTransaction())
                    || Optional.ofNullable(invHeader.getTransType())
                    .map(t -> t.toUpperCase().contains(transfer.toUpperCase()))
                    .orElse(false)) {
                log.error("---> IntegrationService.syncErpGL() ---> (I) ---> transfer: {}", transfer);
                return;
            }

            List<AccountResponse> responseStream = invAccountingService.getInvAccountByHeader(context, invHeader.getId());
            Set<String> resolvedPostableAccountCodes = postableAccountCodes == null
                    ? accountUsageValidator.loadPostableAccountCodes(
                            context, "IntegrationService.syncErpGL.headerId=" + header)
                    : postableAccountCodes;
            accountUsageValidator.validateCodes(
                    context,
                    responseStream.stream().map(AccountResponse::getAccounting).toList(),
                    resolvedPostableAccountCodes,
                    "IntegrationService.syncErpGL.headerId=" + header);
            List<CoElement> elements = new ArrayList<>();
            List<Long> invAccountIds = new ArrayList<>();
            if (responseStream != null && !responseStream.isEmpty()) {
                invAccountIds = responseStream.stream().map(AccountResponse::getId).toList();

            }
            List<InvAccounting> invAccountingS = invAccountingService.getByIds(context, invAccountIds);
            elements = coElementService.getByInvAccountIds(context, invAccountIds);
            GlTransHeaderDTO glHeader = ErpGL.from(context, invHeader, responseStream, elements, invAccountingS);
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent(event);
            eventRequest.setPayload(JsonObject.mapFrom(glHeader).getMap());
            eventPublish.publish(erpTopic, context.getCompanyId(), eventRequest, invHeader.getCode());
            log.info("publish topic {} msg {}", erpTopic.trim(), JsonObject.mapFrom(glHeader).encode());
        } catch (BusinessException ex) {
            log.warn("[LEAF_ACCOUNT][SYNC_GL_REJECT] companyId={} headerId={} error={}",
                    context.getCompanyId(), header, ex.getMessage(), ex);
            throw ex;
        } catch (Exception ex) {
            log.error("sync erp gl error", ex);
            throw new BusinessException("Sync ERP-GL failed", ex);
        }
    }

    public void syncErpGLBatch(RequestContext context, List<Long> headerIds) {
        if (headerIds == null || headerIds.isEmpty()) return;
        log.info("[syncErpGLBatch] Start batch sync {} headers, cid={}", headerIds.size(), context.getCompanyId());
        Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, "IntegrationService.syncErpGLBatch");
        int success = 0, skip = 0, fail = 0;
        List<Long> rejectedHeaderIds = new ArrayList<>();
        List<Long> failedHeaderIds = new ArrayList<>();
        for (Long headerId : headerIds) {
            try {
                syncErpGL(context, headerId, postableAccountCodes);
                success++;
            } catch (BusinessException be) {
                log.warn("[syncErpGLBatch] Skipped headerId={}: {}", headerId, be.getMessage());
                skip++;
                rejectedHeaderIds.add(headerId);
            } catch (Exception ex) {
                log.error("[syncErpGLBatch] Failed headerId={}", headerId, ex);
                fail++;
                failedHeaderIds.add(headerId);
            }
        }
        log.info("[syncErpGLBatch] Done: success={}, skipped={}, failed={}", success, skip, fail);
        if (!rejectedHeaderIds.isEmpty() || !failedHeaderIds.isEmpty()) {
            throw new BusinessException(String.format(
                    "Sync ERP-GL batch failed; rejectedHeaderIds=%s, failedHeaderIds=%s",
                    rejectedHeaderIds, failedHeaderIds));
        }
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncErpGL(RequestContext context, InvHeaderDTO invHeaderDTO, List<InvAccountingDTO> invAccountingDTOs, List<CoElement> elements) {
        Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, "IntegrationService.syncErpGL.dtoHeaderId=" + invHeaderDTO.getId());
        syncErpGL(context, invHeaderDTO, invAccountingDTOs, elements, postableAccountCodes);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncErpGL(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            List<InvAccountingDTO> invAccountingDTOs,
            List<CoElement> elements,
            Set<String> postableAccountCodes
    ) {
        try {
            accountUsageValidator.validateCodes(
                    context,
                    invAccountingDTOs.stream().map(InvAccountingDTO::getAccounting).toList(),
                    postableAccountCodes,
                    "IntegrationService.syncErpGL.dtoHeaderId=" + invHeaderDTO.getId());

            getTenantManager().setCurrentTenant(context.getCompanyId().toString());

            /*if (ObjectUtils.isEmpty(invHeaderDTO.getSiteCode())) {
                log.error("---> IntegrationService.syncErpGL() ---> (I) ---> Not Found SiteID by HeaderID: {}", invHeaderDTO.getId());
                return;
            }*/

            /*boolean hasPrice = siteService.hasManagePrice(context, invHeaderDTO.getSiteCode());
            if (!hasPrice) {
                log.error("---> IntegrationService.syncErpGL() ---> (II) ---> hasPrice: false");
                return;
            }*/

            GlTransHeaderDTO glHeader = ErpGL.fromDTO(context, invHeaderDTO, invAccountingDTOs, elements);
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent(event);
            eventRequest.setPayload(JsonObject.mapFrom(glHeader).getMap());
            eventPublish.publish(erpTopic, context.getCompanyId(), eventRequest);
            log.info("---> Publish Topic: {}, Message: {}", erpTopic.trim(), JsonObject.mapFrom(glHeader).encode());
        } catch (BusinessException e) {
            log.warn("[LEAF_ACCOUNT][SYNC_GL_REJECT] companyId={} headerId={} error={}",
                    context.getCompanyId(), invHeaderDTO.getId(), e.getMessage(), e);
            throw e;
        } catch (Exception e) {
            log.error("---> Sync ERP-GL error: {}", e.getMessage(), e);
            throw new BusinessException("Sync ERP-GL failed", e);
        }
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncCancelErpGL(RequestContext context, InvHeaderDTO headerDTO) {
        if (ObjectUtils.isEmpty(headerDTO)) {
            return;
        }

        Map<String, Object> data = headerDTO.getData();
        if (ObjectUtils.isEmpty(data)) {
            return;
        }

        try {
            getTenantManager().setCurrentTenant(context.getCompanyId().toString());

            Map<String, Object> syncData = new HashMap<>();
            syncData.put("event", "CANCELED");
            syncData.put("uid", Optional.ofNullable(context.getRequester()).orElse("system"));
            syncData.put("glTransHeaderId", data.get("erpGLId"));
            syncData.put("glTransHeaderCode", data.get("erpGLCode"));

            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent(event);
            eventRequest.setPayload(syncData);
            eventPublish.publish(erpTopic, context.getCompanyId(), eventRequest);
            log.info("---> Publish Topic: {}, Message: {}", erpTopic.trim(), data);
        } catch (Exception e) {
            log.error("---> Sync ERP-GL error: {}", e.getMessage(), e);
            throw new BusinessException("Sync cancel ERP-GL failed", e);
        }
    }

    public InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    public TenantManager getTenantManager() {
        return StaticContextAccessor.getBean(TenantManager.class);
    }

}
