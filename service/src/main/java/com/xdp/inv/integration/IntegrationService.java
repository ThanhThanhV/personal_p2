package com.xdp.inv.integration;

import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.dto.ErpGL;
import com.xdp.inv.integration.dto.GlSyncResult;
import com.xdp.inv.integration.dto.GlSyncStatus;
import com.xdp.inv.integration.dto.GlTransHeaderDTO;
import com.xdp.inv.handler.transaction.transfer.TransferAccountingPolicy;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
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
@Slf4j
public class IntegrationService {

    static final String REASON_HEADER_NOT_FOUND = "INV_HEADER_NOT_FOUND";
    static final String REASON_NOT_APPROVED = "INV_HEADER_NOT_APPROVED";
    static final String REASON_NO_ELIGIBLE_ACCOUNTING = "NO_ELIGIBLE_ACCOUNTING";

    @Autowired
    InvAccountingService invAccountingService;

    @Autowired
    CoElementService coElementService;

    @Autowired
    MdInventoryCatalog mdCatalog;

    @Autowired
    AccountUsageValidator accountUsageValidator;

    @Autowired
    EventPublish eventPublish;

    @Autowired
    InvTransactionRepo invTransactionRepo;

    @Autowired
    LotTransactionRepo lotTransactionRepo;

    @Autowired
    InvAccountingRepo invAccountingRepo;

    @Value("${nspace.service.erp.gl.sync.topic:erp-accounting-service-v2}")
    String erpTopic;

    @Value("${nspace.service.erp.gl.sync.event:CREATE_GL_SCM}")
    String event;

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public GlSyncResult syncErpGL(RequestContext context, Long headerId) {
        return syncErpGL(context, headerId, null);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public GlSyncResult syncErpGL(
            RequestContext context,
            Long headerId,
            Set<String> postableAccountCodes
    ) {
        try {
            getTenantManager().setCurrentTenant(context.getCompanyId().toString());
            InvHeader invHeader = getInvHeaderService().findById(context, headerId);
            if (invHeader == null) {
                return GlSyncResult.skipped(headerId, REASON_HEADER_NOT_FOUND);
            }
            if (!invHeader.getStatus().equals(ApplicationConstants.STATUS_APPROVED)) {
                return GlSyncResult.skipped(headerId, REASON_NOT_APPROVED);
            }

            boolean isTransferV2 = isTransferV2Header(invHeader.getTransaction());
            boolean isLegacyTransfer = isLegacyTransferHeader(
                    invHeader.getTransaction(), invHeader.getTransType());
            List<AccountResponse> responseStream = isTransferV2
                    ? loadTransferV2AccountsForHeader(context, headerId)
                    : isLegacyTransfer
                      ? loadTransferAccountsForHeader(context, headerId)
                      : loadStandardAccountsForHeader(context, headerId);

            if (ObjectUtils.isEmpty(responseStream)) {
                log.info("---> IntegrationService.syncErpGL() ---> No price-managed accounting entries for header: {}", headerId);
                return GlSyncResult.skipped(headerId, REASON_NO_ELIGIBLE_ACCOUNTING);
            }
            Set<String> resolvedPostableAccountCodes = postableAccountCodes == null
                    ? accountUsageValidator.loadPostableAccountCodes(
                    context, "IntegrationService.syncErpGL.headerId=" + headerId)
                    : postableAccountCodes;
            accountUsageValidator.validateCodes(
                    context,
                    responseStream.stream().map(AccountResponse::getAccounting).toList(),
                    resolvedPostableAccountCodes,
                    "IntegrationService.syncErpGL.headerId=" + headerId
            );

            List<Long> invAccountIds = responseStream.stream().map(AccountResponse::getId).toList();
            List<InvAccounting> invAccountings = invAccountingService.getByIds(context, invAccountIds);
            List<CoElement> elements = coElementService.getByInvAccountIds(context, invAccountIds);

            GlTransHeaderDTO glHeader = ErpGL.from(context, invHeader, responseStream, elements, invAccountings);
            validateGlTransDetails(headerId, glHeader);
            publishEvent(context, glHeader);
            return GlSyncResult.success(headerId);
        } catch (BusinessException ex) {
            log.warn("[LEAF_ACCOUNT][SYNC_GL_REJECT] companyId={} headerId={} error={}",
                    context.getCompanyId(), headerId, ex.getMessage(), ex);
            throw ex;
        } catch (Exception ex) {
            log.error("sync erp gl error", ex);
            throw new IllegalStateException("ERP GL synchronization failed", ex);
        }
    }

    @Transactional(readOnly = true)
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
                GlSyncResult result = syncErpGL(
                        context, headerId, postableAccountCodes);
                if (result.status() == GlSyncStatus.SUCCESS) {
                    success++;
                } else {
                    skip++;
                }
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
    public GlSyncResult syncErpGL(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            List<InvAccountingDTO> invAccountingDTOs,
            List<CoElement> elements
    ) {
        return syncErpGL(context, invHeaderDTO, invAccountingDTOs, elements, null);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public GlSyncResult syncErpGL(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            List<InvAccountingDTO> invAccountingDTOs,
            List<CoElement> elements,
            Set<String> postableAccountCodes
    ) {
        try {
            if (ObjectUtils.isEmpty(invAccountingDTOs) || invHeaderDTO == null) {
                return GlSyncResult.skipped(
                        invHeaderDTO != null ? invHeaderDTO.getId() : null,
                        REASON_NO_ELIGIBLE_ACCOUNTING
                );
            }

            Set<String> resolvedPostableAccountCodes = postableAccountCodes == null
                    ? accountUsageValidator.loadPostableAccountCodes(
                    context,
                    "IntegrationService.syncErpGL.dtoHeaderId=" + invHeaderDTO.getId())
                    : postableAccountCodes;
            accountUsageValidator.validateCodes(
                    context,
                    invAccountingDTOs.stream()
                            .map(InvAccountingDTO::getAccounting)
                            .toList(),
                    resolvedPostableAccountCodes,
                    "IntegrationService.syncErpGL.dtoHeaderId=" + invHeaderDTO.getId()
            );

            getTenantManager().setCurrentTenant(context.getCompanyId().toString());

            // Lọc các bản ghi hạch toán thuộc dòng chi tiết có Site được cấu hình PRICE
            List<InvAccountingDTO> filteredAccountings = filterAccountingsBySitePrice(context, invHeaderDTO, invAccountingDTOs);
            if (ObjectUtils.isEmpty(filteredAccountings)) {
                log.info("---> IntegrationService.syncErpGL() ---> No price-managed accounting entries to sync for header: {}", invHeaderDTO.getId());
                return GlSyncResult.skipped(
                        invHeaderDTO.getId(), REASON_NO_ELIGIBLE_ACCOUNTING);
            }

            enrichItemIdsFromTransactions(context, invHeaderDTO.getId(), filteredAccountings);
            GlTransHeaderDTO glHeader = ErpGL.fromDTO(context, invHeaderDTO, filteredAccountings, elements);
            validateGlTransDetails(invHeaderDTO.getId(), glHeader);
            publishEvent(context, glHeader);
            return GlSyncResult.success(invHeaderDTO.getId());
        } catch (BusinessException e) {
            log.warn("[LEAF_ACCOUNT][SYNC_GL_REJECT] companyId={} headerId={} error={}",
                    context.getCompanyId(),
                    invHeaderDTO != null ? invHeaderDTO.getId() : null,
                    e.getMessage(), e);
            throw e;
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
            throw new BusinessException("Sync cancel ERP-GL failed", e);
        }
    }

    public InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    public TenantManager getTenantManager() {
        return StaticContextAccessor.getBean(TenantManager.class);
    }

    // ==================== HELPER METHODS ====================

    private void enrichItemIdsFromTransactions(RequestContext context, Long headerId, List<InvAccountingDTO> accountingDTOs) {
        if (ObjectUtils.isEmpty(accountingDTOs) || headerId == null) {
            return;
        }
        List<InvTransaction> transactions;
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            transactions = stream.toList();
        }
        if (ObjectUtils.isEmpty(transactions)) {
            return;
        }
        Map<Long, Long> txIdToItemIdMap = transactions.stream()
                .filter(tx -> tx.getId() != null && tx.getItemId() != null)
                .collect(Collectors.toMap(InvTransaction::getId, InvTransaction::getItemId, (existing, replacement) -> existing));
        for (InvAccountingDTO dto : accountingDTOs) {
            if (dto.getInvTransactionId() != null) {
                Long fetchedItemId = txIdToItemIdMap.get(dto.getInvTransactionId());
                if (fetchedItemId != null) {
                    dto.setItemId(fetchedItemId);
                }
            }
        }
    }

    private void validateGlTransDetails(Long headerId, GlTransHeaderDTO glHeader) {
        if (glHeader == null || ObjectUtils.isEmpty(glHeader.getItems())) {
            return;
        }
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < glHeader.getItems().size(); i++) {
            var item = glHeader.getItems().get(i);
            List<String> missingFields = new ArrayList<>();
            if (item.getAccountId() == null) {
                missingFields.add("accountId");
            }
            if (item.getReferenceItemId() == null) {
                missingFields.add("referenceItemId");
            }
            if (!missingFields.isEmpty()) {
                String errStr = String.format("Dòng %d (description=%s) thiếu %s", i + 1, item.getDescription(), String.join(", ", missingFields));
                errors.add(errStr);
                log.error("[SYNC_ERP_GL_ERROR] HeaderId={} dòng thứ {} (description={}) thiếu trường bắt buộc: {}",
                        headerId, i + 1, item.getDescription(), String.join(", ", missingFields));
            }
        }
        if (!errors.isEmpty()) {
            throw new BusinessException(String.format(
                    "Đồng bộ ERP-GL thất bại cho phiếu headerId=%s do thông tin dòng hạch toán không hợp lệ: %s",
                    headerId, String.join("; ", errors)));
        }
    }
    boolean isTransferV2Header(String transaction) {
        return ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(transaction);
    }

    boolean isLegacyTransferHeader(String transaction, String transType) {
        String transfer = ApplicationConstants.TransactionType.TRN.name();
        return !isTransferV2Header(transaction)
                && (transfer.equalsIgnoreCase(transaction)
                || Optional.ofNullable(transType)
                .map(t -> t.toUpperCase().contains(transfer))
                .orElse(false));
    }

    private boolean isTransferHeader(String transaction, String transType) {
        return isTransferV2Header(transaction)
                || isLegacyTransferHeader(transaction, transType);
    }

    /**
     * TRANSFER V2 hạch toán theo inv_transaction, không theo từng lot_transaction.
     * Chỉ đẩy GL khi cả site nguồn và site đích của một dòng đều quản lý giá,
     * tương đương quy tắc "toàn bộ cặp" của TRN legacy.
     */
    @Transactional(readOnly = true)
    List<AccountResponse> loadTransferV2AccountsForHeader(
            RequestContext context,
            Long headerId
    ) {
        List<InvTransaction> transactions;
        try (Stream<InvTransaction> stream = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            transactions = stream.toList();
        }
        if (ObjectUtils.isEmpty(transactions)) {
            return Collections.emptyList();
        }

        Set<Long> siteIds = transactions.stream()
                .flatMap(transaction -> Stream.of(
                        transaction.getSiteId(), transaction.getToSiteId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> priceManagedSiteIds = getPriceManagedSiteIds(context, siteIds);
        Set<Long> validTransactionIds = transactions.stream()
                .filter(transaction -> transaction.getSiteId() != null
                        && transaction.getToSiteId() != null
                        && TransferAccountingPolicy.requiresPosting(
                                transaction.getSiteId(), transaction.getToSiteId())
                        && Optional.ofNullable(transaction.getTotalAmount())
                        .orElse(java.math.BigDecimal.ZERO)
                        .compareTo(java.math.BigDecimal.ZERO) > 0
                        && priceManagedSiteIds.contains(transaction.getSiteId())
                        && priceManagedSiteIds.contains(transaction.getToSiteId()))
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(validTransactionIds)) {
            return Collections.emptyList();
        }
        try (Stream<AccountResponse> stream = mdCatalog.readCatalogRows(context, invAccountingRepo
                .getInvAccountByTransactionIds(
                        context.getCompanyId(), validTransactionIds)).stream()) {
            return stream.toList();
        }
    }

    private List<AccountResponse> loadTransferAccountsForHeader(RequestContext context, Long headerId) {
        List<LotTransaction> lotTransactions;
        try (Stream<LotTransaction> stream = lotTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            lotTransactions = stream.toList();
        }
        if (ObjectUtils.isEmpty(lotTransactions)) {
            return Collections.emptyList();
        }

        Set<Long> siteIds = lotTransactions.stream().map(LotTransaction::getSiteId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> priceManagedSiteIds = getPriceManagedSiteIds(context, siteIds);

        Map<String, List<LotTransaction>> pairsByRefCode = lotTransactions.stream()
                .filter(lot -> ObjectUtils.isNotEmpty(lot.getRefCode()))
                .collect(Collectors.groupingBy(LotTransaction::getRefCode));

        Set<Long> validLotTransIds = new HashSet<>();

        if (ObjectUtils.isNotEmpty(pairsByRefCode)) {
            for (List<LotTransaction> pair : pairsByRefCode.values()) {
                boolean allSitesPriceManaged = pair.stream()
                        .allMatch(lot -> lot.getSiteId() != null && priceManagedSiteIds.contains(lot.getSiteId()));
                if (allSitesPriceManaged) {
                    pair.forEach(lot -> validLotTransIds.add(lot.getId()));
                }
            }
        } else {
            lotTransactions.stream()
                    .filter(lot -> lot.getSiteId() != null && priceManagedSiteIds.contains(lot.getSiteId()))
                    .forEach(lot -> validLotTransIds.add(lot.getId()));
        }

        if (ObjectUtils.isEmpty(validLotTransIds)) return Collections.emptyList();

        try (Stream<AccountResponse> stream = mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountByLotTransactionIds(context.getCompanyId(), validLotTransIds)).stream()) {
            return stream.toList();
        }
    }

    private List<AccountResponse> loadStandardAccountsForHeader(RequestContext context, Long headerId) {
        List<InvTransaction> invTransactions;
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            invTransactions = stream.toList();
        }
        Set<Long> siteIds = invTransactions.stream().map(InvTransaction::getSiteId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> priceManagedSiteIds = getPriceManagedSiteIds(context, siteIds);

        Set<Long> validInvTransIds = invTransactions.stream()
                .filter(tx -> tx.getSiteId() != null && priceManagedSiteIds.contains(tx.getSiteId()))
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(validInvTransIds)) return Collections.emptyList();

        try (Stream<AccountResponse> stream = mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountByTransactionIds(context.getCompanyId(), validInvTransIds)).stream()) {
            return stream.toList();
        }
    }

    private List<InvAccountingDTO> filterAccountingsBySitePrice(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<InvAccountingDTO> invAccountingDTOs
    ) {
        if (isTransferV2Header(headerDTO.getTransaction())) {
            List<InvTransactionDTO> transactions = headerDTO.getTransactions();
            if (ObjectUtils.isEmpty(transactions) && headerDTO.getId() != null) {
                try (Stream<InvTransaction> stream = invTransactionRepo
                        .findByCompanyIdAndInvHeaderId(
                                context.getCompanyId(), headerDTO.getId())) {
                    transactions = stream.map(transaction -> {
                        InvTransactionDTO dto = new InvTransactionDTO();
                        dto.setId(transaction.getId());
                        dto.setSiteId(transaction.getSiteId());
                        dto.setToSiteId(transaction.getToSiteId());
                        dto.setTotalAmount(transaction.getTotalAmount());
                        return dto;
                    }).toList();
                }
            }
            if (ObjectUtils.isEmpty(transactions)) {
                return Collections.emptyList();
            }
            Set<Long> siteIds = transactions.stream()
                    .flatMap(transaction -> Stream.of(
                            transaction.getSiteId(), transaction.getToSiteId()))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Set<Long> priceManagedSiteIds = getPriceManagedSiteIds(context, siteIds);
            Set<Long> validTransactionIds = transactions.stream()
                    .filter(transaction -> transaction.getSiteId() != null
                            && transaction.getToSiteId() != null
                            && TransferAccountingPolicy.requiresPosting(
                            transaction.getSiteId(), transaction.getToSiteId())
                            && Optional.ofNullable(transaction.getTotalAmount())
                            .orElse(java.math.BigDecimal.ZERO)
                            .compareTo(java.math.BigDecimal.ZERO) > 0
                            && priceManagedSiteIds.contains(transaction.getSiteId())
                            && priceManagedSiteIds.contains(transaction.getToSiteId()))
                    .map(InvTransactionDTO::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            return invAccountingDTOs.stream()
                    .filter(accounting -> accounting.getInvTransactionId() != null
                            && validTransactionIds.contains(
                            accounting.getInvTransactionId()))
                    .toList();
        }

        boolean isTransfer = isTransferHeader(headerDTO.getTransaction(), headerDTO.getTransType());
        if (isTransfer) {
            List<LotTransactionDTO> lotTransactions = headerDTO.getLotTransactions();
            if (ObjectUtils.isNotEmpty(lotTransactions)) {
                Set<Long> siteIds = lotTransactions.stream()
                        .map(LotTransactionDTO::getSiteId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
                Set<Long> priceManagedSiteIds = getPriceManagedSiteIds(context, siteIds);

                Map<String, List<LotTransactionDTO>> pairsByRefCode = lotTransactions.stream()
                        .filter(lot -> ObjectUtils.isNotEmpty(lot.getRefCode()))
                        .collect(Collectors.groupingBy(LotTransactionDTO::getRefCode));

                Set<Long> validLotTransIds = new HashSet<>();
                for (List<LotTransactionDTO> pair : pairsByRefCode.values()) {
                    boolean allSitesPriceManaged = pair.stream()
                            .allMatch(lot -> lot.getSiteId() != null && priceManagedSiteIds.contains(lot.getSiteId()));
                    if (allSitesPriceManaged) {
                        pair.forEach(lot -> validLotTransIds.add(lot.getId()));
                    }
                }

                return invAccountingDTOs.stream()
                        .filter(acc -> acc.getLotTransactionId() != null && validLotTransIds.contains(acc.getLotTransactionId()))
                        .toList();
            }
        }

        Map<Long, Long> lineSiteMap = buildLineSiteMap(context, headerDTO, invAccountingDTOs);
        Set<Long> priceManagedSiteIds = getPriceManagedSiteIds(context, new HashSet<>(lineSiteMap.values()));

        return invAccountingDTOs.stream().filter(acc -> {
            Long siteId = acc.getInvTransactionId() != null
                    ? lineSiteMap.get(acc.getInvTransactionId())
                    : acc.getLotTransactionId() != null
                      ? lineSiteMap.get(acc.getLotTransactionId())
                      : null;
            return siteId != null && priceManagedSiteIds.contains(siteId);
        }).toList();
    }

    private Map<Long, Long> buildLineSiteMap(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<InvAccountingDTO> invAccountingDTOs
    ) {
        Map<Long, Long> lineSiteMap = new HashMap<>();

        // 1. Uu tien lay tu headerDTO neu da co transactions hoac lotTransactions
        if (ObjectUtils.isNotEmpty(headerDTO.getTransactions())) {
            headerDTO.getTransactions().forEach(tx -> {
                if (tx.getId() != null && tx.getSiteId() != null) lineSiteMap.put(tx.getId(), tx.getSiteId());
            });
        }
        if (ObjectUtils.isNotEmpty(headerDTO.getLotTransactions())) {
            headerDTO.getLotTransactions().forEach(lot -> {
                if (lot.getId() != null && lot.getSiteId() != null) lineSiteMap.put(lot.getId(), lot.getSiteId());
            });
        }

        // 2. Tra cuu tu DB neu headerDTO chua duoc gan danh sach dong chi tiet
        Set<Long> missingInvTransIds = invAccountingDTOs.stream()
                .map(InvAccountingDTO::getInvTransactionId)
                .filter(id -> id != null && !lineSiteMap.containsKey(id))
                .collect(Collectors.toSet());

        Set<Long> missingLotTransIds = invAccountingDTOs.stream()
                .map(InvAccountingDTO::getLotTransactionId)
                .filter(id -> id != null && !lineSiteMap.containsKey(id))
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(lineSiteMap) && headerDTO.getId() != null) {
            try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerDTO.getId())) {
                stream.forEach(tx -> {
                    if (tx.getSiteId() != null) lineSiteMap.put(tx.getId(), tx.getSiteId());
                });
            }
            try (Stream<LotTransaction> stream = lotTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerDTO.getId())) {
                stream.forEach(lot -> {
                    if (lot.getSiteId() != null) lineSiteMap.put(lot.getId(), lot.getSiteId());
                });
            }
        } else {
            if (ObjectUtils.isNotEmpty(missingInvTransIds)) {
                invTransactionRepo.findAllById(missingInvTransIds).forEach(tx -> {
                    if (tx.getSiteId() != null) lineSiteMap.put(tx.getId(), tx.getSiteId());
                });
            }
            if (ObjectUtils.isNotEmpty(missingLotTransIds)) {
                lotTransactionRepo.findAllById(missingLotTransIds).forEach(lot -> {
                    if (lot.getSiteId() != null) lineSiteMap.put(lot.getId(), lot.getSiteId());
                });
            }
        }

        return lineSiteMap;
    }

    private Set<Long> getPriceManagedSiteIds(RequestContext context, Set<Long> siteIds) {
        if (ObjectUtils.isEmpty(siteIds)) return Collections.emptySet();
        Map<Long, SiteDTO> siteMap = mdCatalog.sitesByIds(context, siteIds);
        if (ObjectUtils.isEmpty(siteMap)) return Collections.emptySet();

        return siteMap.entrySet().stream()
                .filter(e -> e.getValue() != null && ConfigUtils.hasManageType(e.getValue().getConfig(), ApplicationConstants.ManageType.PRICE.key()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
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
        log.info("---> Publish Topic: {}, Message: {}", erpTopic.trim(), JsonObject.mapFrom(glHeader).encode());
    }

}
