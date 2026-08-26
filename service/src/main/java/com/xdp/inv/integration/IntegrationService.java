package com.xdp.inv.integration;


import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.dto.ErpGL;
import com.xdp.inv.integration.dto.GlSyncResult;
import com.xdp.inv.integration.dto.GlSyncStatus;
import com.xdp.inv.integration.dto.GlTransHeaderDTO;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.CoElementService;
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
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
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

    static final String REASON_NOT_APPROVED = "INV_HEADER_NOT_APPROVED";
    static final String REASON_LEGACY_TRN = "LEGACY_TRN";
    static final String REASON_NO_ELIGIBLE_ACCOUNTING = "NO_ELIGIBLE_ACCOUNTING";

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
    public GlSyncResult syncErpGL(RequestContext context, Long header) {
        try {
            getTenantManager().setCurrentTenant(context.getCompanyId().toString());
            InvHeader invHeader = getInvHeaderService().findById(context, header);
            if (!invHeader.getStatus().equals(ApplicationConstants.STATUS_APPROVED)) {
                return GlSyncResult.skipped(header, REASON_NOT_APPROVED);
            }

            /*boolean hasPrice = siteService.hasManagePrice(context, invHeader.getSiteCode());
            if (!hasPrice) {
                log.error("---> IntegrationService.syncErpGL() ---> (I) ---> hasPrice: false");
                return;
            }*/

            if (isLegacyTransferHeader(
                    invHeader.getTransaction(),
                    invHeader.getTransType())) {
                log.info("---> IntegrationService.syncErpGL() ---> Skip legacy transfer: {}",
                        invHeader.getTransaction());
                return GlSyncResult.skipped(header, REASON_LEGACY_TRN);
            }

            List<AccountResponse> responseStream = isTransferV2Header(invHeader.getTransaction())
                    ? loadTransferV2AccountsForHeader(context, invHeader.getId())
                    : invAccountingService.getInvAccountByHeader(context, invHeader.getId());
            if (ObjectUtils.isEmpty(responseStream)) {
                log.info("---> IntegrationService.syncErpGL() ---> Skip empty GL | headerId={} code={} type={}",
                        invHeader.getId(), invHeader.getCode(), invHeader.getTransaction());
                return GlSyncResult.skipped(header, REASON_NO_ELIGIBLE_ACCOUNTING);
            }
            List<CoElement> elements = new ArrayList<>();
            List<Long> invAccountIds = new ArrayList<>();
            if (responseStream != null && !responseStream.isEmpty()) {
                invAccountIds = responseStream.stream().map(AccountResponse::getId).toList();

            }
            List<InvAccounting> invAccountingS = invAccountingService.getByIds(context, invAccountIds);
            elements = coElementService.getByInvAccountIds(context, invAccountIds);
            GlTransHeaderDTO glHeader = ErpGL.from(context, invHeader, responseStream, elements, invAccountingS);
            publishEvent(context, glHeader);
            return GlSyncResult.success(header);
        } catch (Exception ex) {
            log.error("sync erp gl error", ex);
            throw new IllegalStateException("ERP GL synchronization failed", ex);
        }
    }

    public void syncErpGLBatch(RequestContext context, List<Long> headerIds) {
        if (headerIds == null || headerIds.isEmpty()) return;
        log.info("[syncErpGLBatch] Start batch sync {} headers, cid={}", headerIds.size(), context.getCompanyId());
        int success = 0, skip = 0, fail = 0;
        for (Long headerId : headerIds) {
            try {
                GlSyncResult result = syncErpGL(context, headerId);
                if (result.status() == GlSyncStatus.SUCCESS) {
                    success++;
                } else {
                    skip++;
                }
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
    public GlSyncResult syncErpGL(RequestContext context, InvHeaderDTO invHeaderDTO,
                                  List<InvAccountingDTO> invAccountingDTOs, List<CoElement> elements) {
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

            List<InvAccountingDTO> accountingRows = isTransferV2Header(invHeaderDTO.getTransaction())
                    ? filterTransferV2Accounting(context, invHeaderDTO, invAccountingDTOs)
                    : invAccountingDTOs;
            if (ObjectUtils.isEmpty(accountingRows)) {
                log.info("---> IntegrationService.syncErpGL() ---> Skip empty DTO GL | headerId={} code={} type={}",
                        invHeaderDTO.getId(), invHeaderDTO.getCode(), invHeaderDTO.getTransaction());
                return GlSyncResult.skipped(invHeaderDTO.getId(), REASON_NO_ELIGIBLE_ACCOUNTING);
            }
            GlTransHeaderDTO glHeader = ErpGL.fromDTO(context, invHeaderDTO, accountingRows, elements);
            publishEvent(context, glHeader);
            return GlSyncResult.success(invHeaderDTO.getId());
        } catch (Exception e) {
            log.error("---> Sync ERP-GL error: {}", e.getMessage(), e);
            throw new IllegalStateException("ERP GL synchronization failed", e);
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

    public TenantManager getTenantManager() {
        return StaticContextAccessor.getBean(TenantManager.class);
    }

    // ==================== HELPER METHODS ====================

    boolean isTransferV2Header(String transaction) {
        return ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(transaction);
    }

    boolean isLegacyTransferHeader(String transaction, String transType) {
        // TRANSFER V2 có thể dùng transType chứa "TRN" nhưng vẫn phải đẩy GL.
        // Chỉ transaction TRN thực sự mới thuộc luồng legacy bị skip ở nhánh beta.
        return ApplicationConstants.TransactionType.TRN.getValue().equalsIgnoreCase(transaction);
    }

    List<AccountResponse> loadTransferV2AccountsForHeader(
            RequestContext context,
            Long headerId
    ) {
        List<InvTransaction> transactions;
        try (Stream<InvTransaction> stream = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            transactions = stream.toList();
        }
        Set<Long> priceManagedSiteIds = loadPriceManagedSiteIds(
                context,
                transactions.stream()
                        .flatMap(transaction -> Stream.of(transaction.getSiteId(), transaction.getToSiteId()))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet()));
        Set<Long> validTransactionIds = transactions.stream()
                    .filter(transaction -> isGlEligibleTransfer(transaction, priceManagedSiteIds))
                    .map(InvTransaction::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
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
            Set<Long> priceManagedSiteIds = loadPriceManagedSiteIds(
                    context,
                    header.getTransactions().stream()
                            .flatMap(transaction -> Stream.of(transaction.getSiteId(), transaction.getToSiteId()))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet()));
            validTransactionIds = header.getTransactions().stream()
                    .filter(transaction -> isGlEligibleTransfer(transaction, priceManagedSiteIds))
                    .map(InvTransactionDTO::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        } else {
            List<InvTransaction> transactions;
            try (Stream<InvTransaction> stream = invTransactionRepo
                    .findByCompanyIdAndInvHeaderId(
                            context.getCompanyId(), header.getId())) {
                transactions = stream.toList();
            }
            Set<Long> priceManagedSiteIds = loadPriceManagedSiteIds(
                    context,
                    transactions.stream()
                            .flatMap(transaction -> Stream.of(transaction.getSiteId(), transaction.getToSiteId()))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet()));
            validTransactionIds = transactions.stream()
                        .filter(transaction -> isGlEligibleTransfer(transaction, priceManagedSiteIds))
                        .map(InvTransaction::getId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        }
        return accountingRows.stream()
                .filter(accounting -> accounting.getInvTransactionId() != null
                        && validTransactionIds.contains(accounting.getInvTransactionId()))
                .toList();
    }

    private Set<Long> loadPriceManagedSiteIds(RequestContext context, Set<Long> siteIds) {
        if (ObjectUtils.isEmpty(siteIds)) {
            return Collections.emptySet();
        }
        return siteService.getMapByIds(context, siteIds).values().stream()
                .filter(Objects::nonNull)
                .filter(site -> SiteService.hasManageType(
                        site.getConfig(), ApplicationConstants.ManageType.PRICE.key()))
                .map(SiteDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private boolean isGlEligibleTransfer(InvTransaction transaction, Set<Long> priceManagedSiteIds) {
        return transaction.getSiteId() != null
                && transaction.getToSiteId() != null
                && transaction.getTotalAmount().compareTo(java.math.BigDecimal.ZERO) > 0
                && priceManagedSiteIds.contains(transaction.getSiteId())
                && priceManagedSiteIds.contains(transaction.getToSiteId());
    }

    private boolean isGlEligibleTransfer(InvTransactionDTO transaction, Set<Long> priceManagedSiteIds) {
        return transaction.getSiteId() != null
                && transaction.getToSiteId() != null
                && Optional.ofNullable(transaction.getTotalAmount()).orElse(java.math.BigDecimal.ZERO)
                .compareTo(java.math.BigDecimal.ZERO) > 0
                && priceManagedSiteIds.contains(transaction.getSiteId())
                && priceManagedSiteIds.contains(transaction.getToSiteId());
    }

    private void publishEvent(RequestContext context, GlTransHeaderDTO glHeader) {
        EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
        eventRequest.setCompanyId(context.getCompanyId());
        eventRequest.setEvent(event);
        eventRequest.setPayload(JsonObject.mapFrom(glHeader).getMap());
        eventPublish.publish(
                erpTopic,
                context.getCompanyId(),
                eventRequest,
                glHeader.getReferenceDocument()
        );
        log.info("---> Publish Topic: {}, Message: {}",
                erpTopic.trim(), JsonObject.mapFrom(glHeader).encode());
    }

}
