package com.xdp.inv.integration;


import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.dto.ErpGL;
import com.xdp.inv.integration.dto.GlTransHeaderDTO;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.SiteService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    InvTransactionRepo invTransactionRepo;

    @Autowired
    EventPublish eventPublish;

    @Value("${nspace.service.erp.gl.sync.topic:erp-accounting-service-v2}")
    String erpTopic;

    @Value("${nspace.service.erp.gl.sync.event:CREATE_GL_SCM}")
    String event;

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncErpGL(RequestContext context, Long header) {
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

            String legacyTransfer = ApplicationConstants.TransactionType.TRN.name();
            if (legacyTransfer.equalsIgnoreCase(invHeader.getTransaction())
                    || Optional.ofNullable(invHeader.getTransType())
                    .map(t -> t.toUpperCase().contains(legacyTransfer))
                    .orElse(false)) {
                log.info("---> IntegrationService.syncErpGL() ---> Skip legacy transfer: {}", legacyTransfer);
                return;
            }

            List<AccountResponse> responseStream = isTransferV2(invHeader.getTransaction())
                    ? loadTransferV2AccountsForHeader(context, invHeader.getId())
                    : invAccountingService.getInvAccountByHeader(context, invHeader.getId());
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
        } catch (Exception ex) {
            log.error("sync erp gl error", ex);
        }
    }

    public void syncErpGLBatch(RequestContext context, List<Long> headerIds) {
        if (headerIds == null || headerIds.isEmpty()) return;
        log.info("[syncErpGLBatch] Start batch sync {} headers, cid={}", headerIds.size(), context.getCompanyId());
        int success = 0, skip = 0, fail = 0;
        for (Long headerId : headerIds) {
            try {
                syncErpGL(context, headerId);
                success++;
            } catch (BusinessException be) {
                log.warn("[syncErpGLBatch] Skipped headerId={}: {}", headerId, be.getMessage());
                skip++;
            } catch (Exception ex) {
                log.error("[syncErpGLBatch] Failed headerId={}", headerId, ex);
                fail++;
            }
        }
        log.info("[syncErpGLBatch] Done: success={}, skipped={}, failed={}", success, skip, fail);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void syncErpGL(RequestContext context, InvHeaderDTO invHeaderDTO, List<InvAccountingDTO> invAccountingDTOs, List<CoElement> elements) {
        try {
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

            List<InvAccountingDTO> accountingRows = isTransferV2(invHeaderDTO.getTransaction())
                    ? filterTransferV2Accounting(context, invHeaderDTO, invAccountingDTOs)
                    : invAccountingDTOs;
            GlTransHeaderDTO glHeader = ErpGL.fromDTO(context, invHeaderDTO, accountingRows, elements);
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent(event);
            eventRequest.setPayload(JsonObject.mapFrom(glHeader).getMap());
            eventPublish.publish(erpTopic, context.getCompanyId(), eventRequest);
            log.info("---> Publish Topic: {}, Message: {}", erpTopic.trim(), JsonObject.mapFrom(glHeader).encode());
        } catch (Exception e) {
            log.error("---> Sync ERP-GL error: {}", e.getMessage(), e);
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
        }
    }

    public InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    boolean isTransferV2(String transaction) {
        return ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(transaction);
    }

    List<AccountResponse> loadTransferV2AccountsForHeader(
            RequestContext context,
            Long headerId
    ) {
        Set<Long> validTransactionIds;
        try (Stream<InvTransaction> stream = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            validTransactionIds = stream
                    .filter(transaction -> isPriceManagedTransfer(context, transaction))
                    .map(InvTransaction::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        }
        if (validTransactionIds.isEmpty()) {
            return Collections.emptyList();
        }
        try (Stream<AccountResponse> stream = invAccountingService
                .getAccountByTransactionIds(context, validTransactionIds)) {
            return stream.toList();
        }
    }

    private List<InvAccountingDTO> filterTransferV2Accounting(
            RequestContext context,
            InvHeaderDTO header,
            List<InvAccountingDTO> accountingRows
    ) {
        if (ObjectUtils.isEmpty(accountingRows)) {
            return Collections.emptyList();
        }
        Set<Long> validTransactionIds;
        if (ObjectUtils.isNotEmpty(header.getTransactions())) {
            validTransactionIds = header.getTransactions().stream()
                    .filter(transaction -> isPriceManagedTransfer(context, transaction))
                    .map(InvTransactionDTO::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        } else {
            try (Stream<InvTransaction> stream = invTransactionRepo
                    .findByCompanyIdAndInvHeaderId(
                            context.getCompanyId(), header.getId())) {
                validTransactionIds = stream
                        .filter(transaction -> isPriceManagedTransfer(context, transaction))
                        .map(InvTransaction::getId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
            }
        }
        return accountingRows.stream()
                .filter(accounting -> accounting.getInvTransactionId() != null
                        && validTransactionIds.contains(accounting.getInvTransactionId()))
                .toList();
    }

    private boolean isPriceManagedTransfer(
            RequestContext context,
            InvTransaction transaction
    ) {
        return transaction.getSiteId() != null
                && transaction.getToSiteId() != null
                && Boolean.TRUE.equals(siteService.hasManagePrice(context, transaction.getSiteId()))
                && Boolean.TRUE.equals(siteService.hasManagePrice(context, transaction.getToSiteId()));
    }

    private boolean isPriceManagedTransfer(
            RequestContext context,
            InvTransactionDTO transaction
    ) {
        return transaction.getSiteId() != null
                && transaction.getToSiteId() != null
                && Boolean.TRUE.equals(siteService.hasManagePrice(context, transaction.getSiteId()))
                && Boolean.TRUE.equals(siteService.hasManagePrice(context, transaction.getToSiteId()));
    }

    public TenantManager getTenantManager() {
        return StaticContextAccessor.getBean(TenantManager.class);
    }

}
