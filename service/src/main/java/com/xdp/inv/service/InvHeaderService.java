package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.dto.pos.PosEventConstants;
import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.projection.InvHeaderProjection;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.InvResponse;
import com.xdp.inv.dto.response.InvResponseV2;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.dto.response.TransferV2DetailResponse;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.cancel_document.process.CancellationExecutionContext;
import com.xdp.inv.handler.import_data.ImportHandlerFactory;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.transaction.TransactionProcessor;
import com.xdp.inv.handler.transaction.transfer.TransferV2InvariantValidator;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.integration.TransferSerialDispatcher;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_NEW;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderService {

    @PersistenceContext
    EntityManager entityManager;

    final InvHeaderRepo repo;
    final InvTransactionRepo invTransactionRepo;
    final LotTransactionRepo lotTransactionRepo;
    final LotTransactionCustomRepo lotTransactionCustomRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final TransactionTypeMappingService transactionTypeMappingService;
    // final SiteService siteService;
    // final WorkflowConfigService workflowConfigService;
    final WorkflowService workflowService;
    final SupportService supportService;
    final UnitSharedService unitSharedService;
    final TransactionTypeSharedService transactionTypeSharedService;
    final RedisLockService redisLockService;
    final TransferSerialDispatcher transferSerialDispatcher;
    final AccountUsageValidator accountUsageValidator;

    private ImportHandlerFactory getImportHandlerFactory() {
        return StaticContextAccessor.getBean(ImportHandlerFactory.class);
    }

    protected TransactionProcessor getTransactionProcessor() {
        return StaticContextAccessor.getBean(TransactionProcessor.class);
    }

    private DocumentHandlerFactory getDocumentHandlerFactory() {
        return StaticContextAccessor.getBean(DocumentHandlerFactory.class);
    }

    private CalculationHandlerFactory getCalculationHandlerFactory() {
        return StaticContextAccessor.getBean(CalculationHandlerFactory.class);
    }

    private InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    private InvAccountingRepo getInvAccountingRepo() {
        return StaticContextAccessor.getBean(InvAccountingRepo.class);
    }

    private LotTransactionService getLotTransactionService() {
        return StaticContextAccessor.getBean(LotTransactionService.class);
    }

    private InvTransactionService getItemTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    private ItemWarehouseService getItemWarehouseService() {
        return StaticContextAccessor.getBean(ItemWarehouseService.class);
    }

    private ItemWarehouseAllocationService getItemWarehouseAllocationService() {
        return StaticContextAccessor.getBean(ItemWarehouseAllocationService.class);
    }

    private ItemService getItemService() {
        return StaticContextAccessor.getBean(ItemService.class);
    }

    private LogSyncDataService getLogSyncDataService() {
        return StaticContextAccessor.getBean(LogSyncDataService.class);
    }

    private InvAccountingService getInvAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
    }

    Set<String> validateApprovalPostingAccounts(
            RequestContext context, InvHeaderDTO headerDTO, String source
    ) {
        return validateApprovalPostingAccounts(context, headerDTO, source, null);
    }

    private Set<String> validateApprovalPostingAccounts(
            RequestContext context, InvHeaderDTO headerDTO, String source,
            Set<String> preloadedPostableAccountCodes
    ) {
        List<com.xdp.inv.dto.response.AccountResponse> accounts =
                getInvAccountingService().getInvAccountByHeader(context, headerDTO.getId());
        if (accounts.isEmpty()) {
            return preloadedPostableAccountCodes == null ? Set.of() : preloadedPostableAccountCodes;
        }
        Set<String> postableAccountCodes = preloadedPostableAccountCodes == null
                ? accountUsageValidator.loadPostableAccountCodes(context, source)
                : preloadedPostableAccountCodes;
        accountUsageValidator.validateCodes(
                context,
                accounts.stream().map(com.xdp.inv.dto.response.AccountResponse::getAccounting).toList(),
                postableAccountCodes,
                source
        );
        return postableAccountCodes;
    }

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, InvHeaderDTO dto) {
        if (StringUtils.isNotEmpty(dto.getCode())) {
            boolean exists = repo.existsAllByCompanyIdAndCode(context.getCompanyId(), dto.getCode());
            if (exists) {
                throw new BusinessException(ValidationCode.inv_header_code_exists);
            }
        }
    }

    @Transactional
    public InvHeader create(RequestContext context, InvHeaderDTO dto) {
        // Lay thong tin don vi tien te mac dinh
        UnitInfo unitInfo = unitSharedService.getUnitBaseInfo(context.getCompanyId());
        dto.setCurrency(ObjectUtils.isNotEmpty(unitInfo) ? unitInfo.getCode() : "VND");
        dto.setExchangeRate(BigDecimal.ONE);
        // Validate du lieu
        validate(context, dto, null, false);
        // Validate du lieu
        validateAndBindTransactionType(context, dto);
        // Check trung
        checkExists(context, dto);

        // Build entity
        InvHeader entity = InvHeader.of(context, dto);
        entity.setCode(generateCode(context, dto));
        entity.setDocumentNo(generateDocumentNo(context, dto));

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, entity.getTransDate());

        // Xu ly tao cac danh sach lot transaction neu co
        /*if (ObjectUtils.isNotEmpty(dto.getLotTransactionDTOs())) {
            List<LotTransactionDTO> resultDTOs = getLotTransactionService().processSaveByAdjust(context, entity, dto.getLotTransactionDTOs());
            BigDecimal totalAmount = calculateTotalAmount(resultDTOs);
            entity.setTotalAmount(totalAmount);
        }*/
        entity = repo.save(entity);

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        return entity;
    }

    @Transactional
    public InvResponse createV2(RequestContext context, InvRequest request) {
        if (ObjectUtils.isEmpty(request) || ObjectUtils.isEmpty(request.getHeader())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        InvHeaderDTO dto = request.getHeader();
        UnitInfo unitInfo = unitSharedService.getUnitBaseInfo(context.getCompanyId());
        dto.setCurrency(ObjectUtils.isNotEmpty(unitInfo) ? unitInfo.getCode() : "VND");
        dto.setExchangeRate(BigDecimal.ONE);
        dto.init(context);
        // Validate du lieu
        validate(context, dto, null, false);
        validateAndBindTransactionType(context, dto);
        checkExists(context, dto);

        InvHeader header = InvHeader.of(context, dto);
        header.setDocumentNo(generateDocumentNo(context, dto));
        header.setCode(generateCode(context, dto));

        // Xu ly tao cac danh sach lot transaction neu co
        /*if (ObjectUtils.isNotEmpty(dto.getLotTransactionDTOs())) {
            List<LotTransactionDTO> resultDTOs = getLotTransactionService().processSaveByAdjust(
                    context, header, dto.getLotTransactionDTOs());
            BigDecimal totalAmount = calculateTotalAmount(resultDTOs);
            header.setTotalAmount(totalAmount);
        }*/

        // save header
        header = repo.save(header);

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, header);

        // Validate from processSave
        validateProcessSave(header);

        String transType = dto.getTransType().toUpperCase(Locale.ROOT);

        Map<Long, List<InfoMessageDTO>> infoMessages = processV2Details(context, header, transType, request);
        if (TransactionType.TRANSFER.getValue().equals(header.getTransaction())) {
            transferSerialDispatcher.createDraft(context, header.getId());
        }

        dto.setId(header.getId());
        return new InvResponse().buildInfoResponse(dto, infoMessages);
    }

    /**
     * Tạo phiếu hủy (cancel document) và approve ngay — dùng cho luồng POS cancel.
     * Sau khi create, tự động approve để đảo ngược tồn kho (LotMaster, ItemWarehouse, ItemSite).
     */
    @Transactional
    public void createAndApproveCancelDocumentForPos(RequestContext context, InvHeader originalHeader) {
        // 1. Lấy code của phiếu gốc trước khi tạo phiếu hủy
        String originalCode = originalHeader.getCode();

        // 2. Tạo phiếu hủy (status=NEW, refCode=originalCode, refType=DOCUMENT_CANCEL)
        createCancelDocument(context, Set.of(originalHeader.getId()), "cancel");

        // 3. Tìm phiếu hủy vừa tạo theo refCode + refType
        InvHeader cancelHeader = repo.findByCompanyIdAndRefCodeAndRefType(
                context.getCompanyId(),
                originalCode,
                ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
        ).orElseThrow(() -> new BusinessException(ValidationCode.inv_header_validate_not_found));

        // 4. Approve ngay — đảo ngược tồn kho + set cancel document status=1
        InvHeaderDTO cancelDTO = getById(context, cancelHeader.getId());
        processSyncForPos(context, cancelDTO, ApplicationConstants.STATUS_NEW);

        // 5. Cập nhật phiếu gốc → status = CANCELLED (4)
        repo.updateStatus(context.getCompanyId(), Set.of(originalHeader.getId()), ApplicationConstants.STATUS_CANCELLED);

        log.info("---> InvHeaderService.createAndApproveCancelDocumentForPos() ---> Cancel approved. cancelId={}, originalId={}, refCode={}",
                cancelHeader.getId(), originalHeader.getId(), originalCode);
    }

    @Transactional
    public InvHeader createInvHeaderForPos(RequestContext context,
                                           InvHeaderDTO headerDTO,
                                           TransactionRequest<InvTransactionDTO> txRequest) {
        return createInvHeaderForPos(context, headerDTO, txRequest, PosEventConstants.GI_POS_TRANS_TYPE);
    }

    @Transactional
    public InvHeader createInvHeaderForPos(RequestContext context,
                                           InvHeaderDTO headerDTO,
                                           TransactionRequest<InvTransactionDTO> txRequest,
                                           String transType) {
        // Lưu status trước để restore sau — init() sẽ reset về STATUS_NEW
        Integer callerStatus = headerDTO.getStatus();
        headerDTO.init(context);

        // Build entity với code đã được set sẵn (POS-{billId})
        InvHeader header = InvHeader.of(context, headerDTO);
        // Giữ nguyên code từ DTO (không generate lại)
        header.setCode(headerDTO.getCode());
        header.setDocumentNo(headerDTO.getDocumentNo());
        // Restore status mà caller đã set trước init() (InvHeader.of và init() đều hardcode STATUS_NEW)
        if (callerStatus != null) {
            header.setStatus(callerStatus);
        }

        // Kiểm tra kỳ kế toán mở
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, header.getTransDate());

        // Save header
        header = repo.save(header);

        // Lưu mapping loại giao dịch
        transactionTypeMappingService.processSave(context, header);

        // Lưu transactions (chi tiết phiếu)
        if (ObjectUtils.isNotEmpty(txRequest) && ObjectUtils.isNotEmpty(txRequest.getTransactions())) {
            Map<Long, List<InfoMessageDTO>> infoMessages = getTransactionProcessor().process(
                    context,
                    transType,
                    header,
                    txRequest
            );
            log.info("---> InvHeaderService.createInvHeaderForPos() ---> Transactions saved. headerId={}, msgs={}",
                    header.getId(), infoMessages.size());
        }

        return header;
    }

    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderDTO dto) {
        InvHeader entity = findById(context, id);
        rejectLegacyTransfer(entity.getTransaction());
        validate(context, dto, entity, true);

        // Cap nhap Site
        // updateSite(context, entity, dto.getSiteCode(), dto.getToSiteId());

        entity.update(context, dto);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context, dto));
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, entity.getTransDate());

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        return repo.save(entity);
    }

    @Transactional
    public InvResponse updateV2(RequestContext context, Long id, InvRequest request) {
        if (request == null || request.getHeader() == null || id == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        InvHeaderDTO dto = request.getHeader();
        InvHeader entity = findById(context, id);
        rejectLegacyTransfer(entity.getTransaction());
        validate(context, dto, entity, true);
        validateAndBindTransactionType(context, dto);
        // Validate from processSave
        validateProcessSave(entity);

        // Cap nhap Site
        // updateSite(context, entity, dto.getSiteCode(), dto.getToSiteId());

        entity.update(context, dto);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context, dto));
        }

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        // save header
        entity = repo.save(entity);

        String transType = dto.getTransType().toUpperCase(Locale.ROOT);
        Map<Long, List<InfoMessageDTO>> infoMessages = processV2Details(context, entity, transType, request);
        if (TransactionType.TRANSFER.getValue().equals(entity.getTransaction())) {
            transferSerialDispatcher.updateDraft(context, entity.getId());
        }

        return new InvResponse().buildInfoResponse(dto, infoMessages);
    }

    private Map<Long, List<InfoMessageDTO>> processV2Details(
            RequestContext context,
            InvHeader header,
            String transType,
            InvRequest request
    ) {
        if (request.getLotItem() != null) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_legacy_transfer_not_supported);
        }
        TransactionRequest<InvTransactionDTO> item = request.getItem();
        if (!hasDetailWork(item)) {
            return Collections.emptyMap();
        }
        String routingType = ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(header.getTransaction())
                ? ApplicationConstants.TransactionType.TRANSFER.getValue()
                : transType;
        return getTransactionProcessor().process(
                context, routingType, header, item);
    }

    /**
     * Header-only draft is valid. Sentinel deleteIds=-1 is the SDK default and
     * does not represent detail work; only rows or persisted positive IDs do.
     */
    static boolean hasDetailWork(TransactionRequest<?> details) {
        if (details == null) {
            return false;
        }
        if (ObjectUtils.isNotEmpty(details.getTransactions())) {
            return true;
        }
        return Optional.ofNullable(details.getDeleteIds()).orElseGet(Set::of)
                .stream()
                .filter(Objects::nonNull)
                .anyMatch(id -> id > 0);
    }

    /*public void updateSite(RequestContext context, InvHeader entity, Long siteId, Long toSiteId) {
        if (entity == null || siteId == null) return;

        if (!ApplicationConstants.STATUS_NEW.equals(entity.getStatus())) return;

        // if (Objects.equals(entity.getSiteCode(), siteId)) return;

        validateNotAllowChangeSite(entity);

        TransactionType transactionType = TransactionType.fromValue(entity.getTransaction());

        switch (transactionType) {
            case GR -> handleGR(context, entity, siteId);
            case GI -> handleGI(context, entity, siteId);
            case TRN -> handleTRN(context, entity, siteId, toSiteId);
            case ADJ_IN, ADJ_OUT -> handleADJ(context, entity, siteId);
            default -> {
            }
        }
    }*/

    private void validateNotAllowChangeSite(InvHeader entity) {
        String transType = entity.getTransType();
        String refType = entity.getRefType();

        // Loai giao dich
        if (Objects.equals(transType, TransactionType.GR_PO.getValue())
                || Objects.equals(transType, TransactionType.GI_SO.getValue())
        ) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_not_change_site_with_trans_type.getMsg(),
                    transType
            );
        }

        // Chung tu huy
        if (Objects.equals(refType, RefType.DOCUMENT_CANCEL.getValue())) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_change_site_with_cancel_document);
        }
    }

    private void updateInvTransactions(RequestContext context, InvHeader entity, Long siteId) {
        List<InvTransaction> invTransactions =
                getInvTransactionService().findByHeaderId(context, entity.getId());

        if (invTransactions.isEmpty()) return;

        invTransactions.forEach(tx ->
                tx.updateSite(context, entity.getTransaction(), siteId)
        );

        invTransactionRepo.saveAll(invTransactions);
    }

    private List<LotTransaction> getLotTransactions(RequestContext context, InvHeader entity) {
        return lotTransactionRepo.getLotTransactionBy(
                context.getCompanyId(),
                entity.getId(),
                Set.of(-1L)
        ).toList();
    }

    private void deleteLotTransactions(RequestContext context, InvHeader entity) {
        List<LotTransaction> lotTransactions = getLotTransactions(context, entity);
        if (lotTransactions.isEmpty()) return;
        lotTransactionRepo.deleteAll(lotTransactions);
    }

    private void restoreAndDeleteLotTransactions(RequestContext context, InvHeader entity) {
        List<LotTransaction> lotTransactions = getLotTransactions(context, entity);
        if (lotTransactions.isEmpty()) return;

        List<ItemWarehouse> itemWarehouses = getItemWarehouseService().restoreItemWarehouse(context, lotTransactions);

        if (!itemWarehouses.isEmpty()) {
            itemWarehouseRepo.saveAll(itemWarehouses);
        }

        lotTransactionRepo.deleteAll(lotTransactions);
    }

    /*private void handleGR(RequestContext context, InvHeader entity, Long siteId) {
        updateInvTransactions(context, entity, siteId);
    }*/

    /*private void handleGI(RequestContext context, InvHeader entity, Long siteId) {
        updateInvTransactions(context, entity, siteId);
        restoreAndDeleteLotTransactions(context, entity);
        entity.setTotalAmount(0d);
    }*/

    /*private void handleTRN(RequestContext context, InvHeader entity, Long siteId, Long toSiteId) {
        if (!Objects.equals(entity.getSiteCode(), siteId) || !Objects.equals(entity.getToSiteId(), toSiteId)) {
            deleteLotTransactions(context, entity);
        }
    }*/

    /*private void handleADJ(RequestContext context, InvHeader entity, Long siteId) {
        ApplicationConstants.AdjustType adjustType =
                ApplicationConstants.AdjustType.fromValue(entity.getType());

        if (adjustType != ApplicationConstants.AdjustType.DIRECT) return;

        updateInvTransactions(context, entity, siteId);
        deleteLotTransactions(context, entity);
    }*/

    @Transactional
    public InvHeader cloneForMergeLot(RequestContext context, LotMaster lotMaster) {
        InvHeader header = InvHeader.cloneForLot(context, lotMaster);
        // Ưu tiên snapshot của giao dịch nguồn; dữ liệu cũ thiếu snapshot mới fallback Item hiện hành.
        String pricingMethod = Optional.ofNullable(lotMaster.getInvTransactionId())
                .flatMap(id -> invTransactionRepo.findByCompanyIdAndId(context.getCompanyId(), id))
                .map(InvTransaction::getPricingMethod)
                .orElseGet(() -> getItemService().findById(context, lotMaster.getItemId()).getPricingMethod());
        InvTransaction transaction = InvTransaction.cloneForLot(
                context, header, lotMaster, pricingMethod);

        repo.save(header);
        invTransactionRepo.save(transaction);

        // Gan lai cho Lot
        lotMaster.setInvHeaderId(header.getId());
        lotMaster.setInvTransactionId(transaction.getId());

        return header;
    }

    @Transactional
    public void createCancelDocument(RequestContext context, Set<Long> ids, String action) {
        log.info("---> InvHeaderService.createCancelDocument() ---> Start | companyId={} sourceHeaderIds={} action={}",
                context.getCompanyId(), ids, action);
        List<InvHeaderDTO> headerDTOs = getByIds(context, ids).toList();

        if (ObjectUtils.isEmpty(headerDTOs)) {
            throw new BusinessException(ValidationCode.not_found_data);
        }

        // Group theo transaction type
        Map<String, List<InvHeaderDTO>> groupByType =
                headerDTOs.stream()
                        .collect(Collectors.groupingBy(InvHeaderDTO::getTransaction));

        for (Map.Entry<String, List<InvHeaderDTO>> entry : groupByType.entrySet()) {
            String type = entry.getKey();
            log.info("---> InvHeaderService.createCancelDocument() ---> Dispatch | companyId={} type={} " +
                            "headerIds={} headerCodes={}",
                    context.getCompanyId(), type,
                    entry.getValue().stream().map(InvHeaderDTO::getId).toList(),
                    entry.getValue().stream().map(InvHeaderDTO::getCode).toList());
            DocumentHandler handler = getDocumentHandlerFactory().get(type);
            handler.create(context, entry.getValue(), action);
        }
        log.info("---> InvHeaderService.createCancelDocument() ---> Success | companyId={} sourceHeaderIds={}",
                context.getCompanyId(), ids);
    }

    private void checkCancelDocument(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header) ||
                !ValidateUtils.isCancelDocument(header.getTransaction(), header.getRefType())) {
            return;
        }

        DocumentHandler handler = getDocumentHandlerFactory().get(header.getTransaction());
        handler.checkValidate(context, header);
    }

    @Transactional
    public void cancelDocuments(RequestContext context, Set<Long> headerIds, Integer status) {
        // Cap nhap trang thai
        repo.updateStatus(context.getCompanyId(), headerIds, status);

        // Danh dau da huy
        int count = repo.markCanceledByRef(context.getCompanyId(), headerIds);
        log.info("---> InvHeaderService.cancelDocuments() ---> Count: {}", count);
    }

    @Transactional
    public void updateTotalAmount(RequestContext context, InvHeader header) {
        repo.updateTotalAmount(context.getCompanyId(), header.getId());
    }

    @Transactional
    public void updateTotalAmountByLotTrans(RequestContext context, Long headerId) {
        repo.updateTotalAmountByLotTrans(context.getCompanyId(), headerId, "#", Set.of(-1L));
    }

    @Transactional
    public InvHeader disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public InvHeader changeStatus(RequestContext context, Long id, Integer status) {
        InvHeader invHeader = findById(context, id);
        invHeader.changeStatus(context, status);
        return invHeader;
    }

    @Transactional
    public InvHeader enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public InvHeader findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
    }

    @Transactional(readOnly = true)
    public InvResponseV2 findByIdV2(RequestContext context, Long id) {
        InvResponseV2 response = new InvResponseV2();
        InvHeader header = repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
        List<ItemTransactionResponse> items = invTransactionRepo
                .getByInvHeader(context.getCompanyId(), header.getId()).toList();
        response.setHeader(header);
        response.setItems(items);
        return response;
    }

    @Transactional(readOnly = true)
    public InvHeaderDTO getById(RequestContext context, Long id) {
        return repo.getById(context.getCompanyId(), id)
                .map(this::enrichWorkflowConfig)
                .orElseThrow(() -> new EntityNotFoundException(InvHeaderDTO.class, id));
    }

    @Transactional(readOnly = true)
    public TransferV2DetailResponse findTransferDetail(RequestContext context, Long id) {
        InvHeaderDTO header = getById(context, id);
        rejectLegacyTransfer(header.getTransaction());
        if (!TransactionType.TRANSFER.getValue().equalsIgnoreCase(header.getTransaction())) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_equals_transaction);
        }
        return TransferV2DetailResponse.builder()
                .header(header)
                .transactions(getInvTransactionService()
                        .getTransferDetailsByHeaderId(context, id))
                .build();
    }

    @Transactional(readOnly = true)
    public Stream<InvHeaderDTO> getByIds(RequestContext context, Set<Long> ids) {
        return repo.getByIds(context.getCompanyId(), ids)
                .map(this::enrichWorkflowConfig);
    }

    @Transactional(readOnly = true)
    public Stream<InvHeader> findByIds(RequestContext context, Set<Long> ids) {
        return repo.findByIds(context.getCompanyId(), ids);
    }

    private InvHeaderDTO enrichWorkflowConfig(InvHeaderDTO dto) {
        if (dto == null) {
            return null;
        }
        dto.buildConfigWorkflow();
        return dto;
    }

    @Transactional(readOnly = true)
    public Page<InvHeaderDTO> search(RequestContext context, InvHeaderSearch search, Pageable pageable) {
        // Validate search parameters
        if (CompareUtil.compare(search.getStatusWork(), -1)) {
            return repo.searchAll(
                    context.getCompanyId(), context.getRequester(), search.getKeyword(),
                    search.getTransactions(), search.getTranTypes(), search.getCreators(),
                    search.getFromDocumentDate(), search.getToDocumentDate(),
                    search.getCheckFromDate(), search.getCheckToDate(),
                    search.getStatuses(), pageable
            ).map(InvHeaderProjection::toDTO).map(this::enrichWorkflowConfig);
        }
        return repo.searchWithTask(
                context.getCompanyId(), context.getRequester(), search.getKeyword(),
                search.getTransactions(), search.getTranTypes(), search.getCreators(),
                search.getFromDocumentDate(), search.getToDocumentDate(),
                search.getCheckFromDate(), search.getCheckToDate(),
                search.getStatuses(), search.getStatusWork(), pageable
        ).map(InvHeaderProjection::toDTO).map(this::enrichWorkflowConfig);
    }

    public TaskCountResponse countTask(RequestContext context, String transaction) {
        if (ObjectUtils.isEmpty(transaction)) {
            return null;
        }
        Set<String> transactions =
                Objects.equals(TransactionType.ADJ.getValue(), transaction.toUpperCase())
                        ? Set.of(TransactionType.ADJ_IN.getValue(), TransactionType.ADJ_OUT.getValue())
                        : Set.of(transaction);

        return repo.countTaskSummary(context.getCompanyId(), context.getRequester(), transactions);
    }

    @Transactional
    public void calculateTotalAmountByLotTrans(RequestContext context, InvHeader header, Set<Long> ignoreTransactionIds) {
        if (ObjectUtils.isEmpty(header)) {
            return;
        }

        BigDecimal totalAmount = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId(), ignoreTransactionIds)
                .map(item -> {
                    BigDecimal quantity = Optional.ofNullable(item.getQuantity()).orElse(BigDecimal.ZERO);
                    BigDecimal unitCost = Optional.ofNullable(item.getUnitCost()).orElse(BigDecimal.ZERO);
                    return quantity.multiply(unitCost);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        header.setTotalAmount(totalAmount);

        repo.save(header);
    }

    private void validatePendingLotAvailableForTransfer(RequestContext context, InvHeader invHeader) {
        List<LotTransaction> currentLotTransactions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeader.getId(), ApplicationConstants.STATUS_NEW
        );

        if (currentLotTransactions == null || currentLotTransactions.isEmpty()) {
            return;
        }

        // 1. Extract lot codes for check (only source refType)
        Set<Long> lotIds = currentLotTransactions.stream()
                .filter(lt -> Objects.equals(lt.getRefType(), ApplicationConstants.TransferType.SOURCE.getValue()))
                .map(LotTransaction::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (lotIds.isEmpty()) {
            return;
        }

        // 2. Query all LotMasters in batch
        com.xdp.inv.repository.LotMasterRepo lotMasterRepo = StaticContextAccessor.getBean(com.xdp.inv.repository.LotMasterRepo.class);
        Map<Long, LotMaster> lotMasterMap;
        try (Stream<LotMaster> lotMasterStream = lotMasterRepo.findByCompanyIdAndIdInAndStatus(
                context.getCompanyId(), lotIds, ApplicationConstants.STATUS_ACTIVE)) {
            lotMasterMap = lotMasterStream.collect(Collectors.toMap(
                    LotMaster::getId,
                    java.util.function.Function.identity(),
                    (a, b) -> a
            ));
        }

        // 3. Query all pending quantities in batch
        List<Object[]> pendingQtyList = lotTransactionRepo.sumPendingQuantities(
                context.getCompanyId(), lotIds, invHeader.getId()
        );
        Map<Long, BigDecimal> pendingQtyMap = pendingQtyList.stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (BigDecimal) row[1],
                        (a, b) -> a
                ));

        // 4. Gom toàn bộ SOURCE của chính phiếu theo lot. Một transaction AUTO
        // có thể chia nhiều cặp và nhiều transaction có thể cùng dùng một lot;
        // kiểm từng row riêng lẻ sẽ bỏ lọt tổng yêu cầu vượt available.
        Map<Long, BigDecimal> currentQtyMap = currentLotTransactions.stream()
                .filter(lt -> Objects.equals(
                        lt.getRefType(), ApplicationConstants.TransferType.SOURCE.getValue()))
                .filter(lt -> lt.getLotId() != null)
                .collect(Collectors.groupingBy(
                        LotTransaction::getLotId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                lt -> Optional.ofNullable(lt.getQuantity()).orElse(BigDecimal.ZERO),
                                BigDecimal::add)));

        validateAggregatedLotAvailability(lotMasterMap, pendingQtyMap, currentQtyMap);
    }

    /** Tách pure invariant để kiểm thử trường hợp nhiều dòng cùng dùng một lot. */
    static void validateAggregatedLotAvailability(
            Map<Long, LotMaster> lotMasterMap,
            Map<Long, BigDecimal> pendingQtyMap,
            Map<Long, BigDecimal> currentQtyMap
    ) {
        for (Map.Entry<Long, BigDecimal> entry : currentQtyMap.entrySet()) {
            Long lotId = entry.getKey();
            LotMaster lotMaster = lotMasterMap.get(lotId);
            if (lotMaster == null) {
                throw new BusinessException(ValidationCode.lot_transaction_validate_not_found_lot);
            }

            BigDecimal pendingQty = pendingQtyMap.getOrDefault(lotId, BigDecimal.ZERO);
            BigDecimal totalRequestedQty = pendingQty.add(entry.getValue());

            if (totalRequestedQty.compareTo(Optional.ofNullable(lotMaster.getAvailable()).orElse(BigDecimal.ZERO)) > 0) {
                throw new BusinessException(ValidationCode.lot_transaction_validate_insufficient_availability);
            }
        }
    }

    @Transactional
    public InvHeader startRequest(RequestContext context, Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        InvHeader invHeader = findById(context, id);
        rejectLegacyTransfer(invHeader.getTransaction());
        if (TransactionType.TRANSFER.getValue().equals(invHeader.getTransaction())) {
            acquireTransferDocumentLock(context, id);
            entityManager.clear();
            invHeader = findById(context, id);
        }
        log.info("---> InvHeaderService.startRequest() ---> Start | companyId={} headerId={} headerCode={} " +
                        "transaction={} refType={} status={}",
                context.getCompanyId(), invHeader.getId(), invHeader.getCode(), invHeader.getTransaction(),
                invHeader.getRefType(), invHeader.getStatus());
        validate(context, invHeader);

        if (!Objects.equals(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ValidationCode.inv_header_not_init);
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, invHeader.getTransDate());

        // Validate giao dich
        validateTransaction(context, invHeader);

        // Kiem tra du lieu Huy chung tu
        checkCancelDocument(context, invHeader);

        // Xu ly Giu so luong Ton kho, Cap nhap gia cho Giao dich GI
        if (Objects.equals(invHeader.getTransaction(), TransactionType.GI.getValue())) {
            getItemWarehouseAllocationService().processGI(context, invHeader);
        }

        // TRANSFER V2: khóa và đọc lại tồn trước khi gửi workflow.
        if (Objects.equals(invHeader.getTransaction(), TransactionType.TRANSFER.getValue())) {
            acquireTransferStockLocks(context, invHeader.getId());
            entityManager.clear();
            validateTransaction(context, invHeader);
            validatePendingLotAvailableForTransfer(context, invHeader);
        }

        String entity = StringUtils.toEntityName(InvHeader.class);
        String rootType = ApplicationConstants
                .WorkflowRootType
                .resolveFromTransType(invHeader.getTransType(), invHeader.getTransaction());

        // WorkflowConfig workflowConfig = workflowConfigService.findByEntityAndType(context, entity, invHeader.getTransType());
        /*if (StringUtils.isEmpty(workflowConfig.getWorkflowCode())) {
            throw new BusinessException(ValidationCode.not_found_config_workflow);
        }*/

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(invHeader).getMap());
        workflowService.startRequest(context, invHeader.getId(), entity, rootType, invHeader.getCode(), variables);
        log.info("---> InvHeaderService.startRequest() ---> Workflow started | companyId={} headerId={} " +
                        "headerCode={} rootType={}",
                context.getCompanyId(), invHeader.getId(), invHeader.getCode(), rootType);
        invHeader.setStatus(ApplicationConstants.STATUS_PENDING);
        invHeader.setModifiedDate(Instant.now());
        InvHeader saved = repo.save(invHeader);
        log.info("---> InvHeaderService.startRequest() ---> Saved pending | companyId={} headerId={} " +
                        "headerCode={} status={}",
                context.getCompanyId(), saved.getId(), saved.getCode(), saved.getStatus());
        return saved;
    }

    @Transactional
    public InvHeader cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);

        // Validate trang thai
        ValidateUtils.validateStatusCancel(processStatus);

        InvHeader entity = repo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, rootId));

        // Trang thai truoc do
        Integer prevStatus = entity.getStatus();

        List<InvTransaction> invTransactions = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), entity.getId())
                .toList();

        if (shouldProcessBusinessCancel(entity, prevStatus, invTransactions)) {
            // Xu ly Huy giao dich GI, Hoan lai so luong giu kho
            if (Objects.equals(entity.getTransaction(), TransactionType.GI.getValue())) {
                getItemWarehouseAllocationService().cancelAllocation(context, entity.getId());
            }
        }

        if (Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            entity.setStatus(processStatus);
            repo.save(entity);
            return entity;
        }

        String entityName = StringUtils.toEntityName(InvHeader.class);
        String rootType = ApplicationConstants.WorkflowRootType.resolveFromTransType(
                entity.getTransType(), entity.getTransaction());
        workflowService.cancelRequest(context, entity.getId(), entityName, rootType);
        entity.setStatus(processStatus);
        repo.save(entity);

        return entity;
    }

    private boolean shouldProcessBusinessCancel(
            InvHeader entity,
            Integer currentStatus,
            List<InvTransaction> transactions
    ) {
        if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING)
                .contains(currentStatus)) {
            return false;
        }

        if (ObjectUtils.isEmpty(transactions)) {
            return false;
        }

        boolean isCancelDocument = ValidateUtils.isCancelDocument(entity.getTransaction(), entity.getRefType());
        if (isCancelDocument) {
            entity.resetRef();
        }

        return !isCancelDocument;
    }

    @Transactional
    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        if (request == null || status == null || request.getRootId() == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        Long id = Optional.ofNullable(request.getRootId()).orElse(0L);
        if (CompareUtil.compare(id, 0L)) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        InvHeaderDTO headerDTO = getById(context, id);
        rejectLegacyTransfer(headerDTO.getTransaction());
        if (TransactionType.TRANSFER.getValue().equals(headerDTO.getTransaction())) {
            acquireTransferDocumentLock(context, id);
            headerDTO = getById(context, id);
        }
        log.info("---> InvHeaderService.finishRequest() ---> Callback | companyId={} headerId={} headerCode={} " +
                        "transaction={} refType={} currentStatus={} requestedStatus={}",
                context.getCompanyId(), id, headerDTO.getCode(), headerDTO.getTransaction(),
                headerDTO.getRefType(), headerDTO.getStatus(), status);

        // Trang thai cu
        Integer prevStatus = headerDTO.getStatus();

        if (!CompareUtil.compare(headerDTO.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        headerDTO.setStatus(status);
        headerDTO.setModifiedDate(Instant.now());

        // Xu ly Phe duyet du lieu
        if (Objects.equals(status, ApplicationConstants.STATUS_APPROVED)) {
            if (TransactionType.TRANSFER.getValue().equals(headerDTO.getTransaction())) {
                acquireTransferStockLocks(context, id);
                entityManager.clear();
                headerDTO = getById(context, id);
                InvHeader approvalHeader = findById(context, id);
                // Callback approval phải kiểm tra lại toàn bộ transaction, cặp
                // lot và Nợ/Có sau khi đã giữ stock lock. Dữ liệu thiếu/hỏng sẽ
                // trả BusinessException trước khi calculation chạm vào tồn kho.
                validateTransaction(context, approvalHeader);
                validatePendingLotAvailableForTransfer(context, approvalHeader);
                // Refresh snapshot sau khi chờ stock lock nhưng vẫn phải giữ
                // transition workflow đang được callback yêu cầu.
                headerDTO.setStatus(status);
                headerDTO.setModifiedDate(Instant.now());
            }
            processSync(context, headerDTO, prevStatus);
        }
    }

    /**
     * Khóa phiếu được dùng chung bởi save, gửi duyệt và callback approve. Khóa
     * được nhả sau transaction completion nên không có khe hở trước thời điểm
     * database commit.
     */
    private void acquireTransferDocumentLock(RequestContext context, Long headerId) {
        if (context == null || context.getCompanyId() == null || headerId == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), headerId)));
    }

    /**
     * Khóa cùng namespace với các writer tồn kho khác: lot nguồn, item-site và
     * item-warehouse của cả hai vế. Sau khi chờ khóa, caller luôn đọc/validate
     * lại snapshot trong chính transaction hiện tại.
     */
    private void acquireTransferStockLocks(RequestContext context, Long headerId) {
        if (context == null || context.getCompanyId() == null || headerId == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        List<LotTransactionDTO> rows = lotTransactionCustomRepo.getListBy(
                context,
                Set.of(headerId),
                ApplicationConstants.LotAction.TRANSFER.name(),
                Set.of(-1L));
        Set<String> keys = new LinkedHashSet<>();
        for (LotTransactionDTO row : rows) {
            if (ObjectUtils.isNotEmpty(row.getItemCode()) && ObjectUtils.isNotEmpty(row.getSiteCode())) {
                keys.add(RedisLockService.LockKeyBuilder.itemSite(
                        context.getCompanyId(), row.getItemCode(), row.getSiteCode()));
                if (ObjectUtils.isNotEmpty(row.getWarehouseCode())) {
                    keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                            context.getCompanyId(), row.getItemCode(), row.getSiteCode(), row.getWarehouseCode()));
                }
            }
            if (ApplicationConstants.TransferType.SOURCE.getValue().equals(row.getRefType())
                    && ObjectUtils.isNotEmpty(row.getLotCode())) {
                keys.add(RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), row.getLotCode()));
            }
        }
        if (keys.isEmpty()) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_transaction);
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(keys.stream().sorted().toList());
    }

    /**
     * Expose processSync cho luồng POS (bypass workflow nhưng dùng ĐÚNG logic approve).
     * Bao gồm đầy đủ:
     * 1. checkIsOpenPeriod
     * 2. GICalculationHandler.calculate() → cập nhật ItemWarehouse, LotMaster, ItemSite, ItemSiteHistory
     * 3. IntegrationService.syncErpGL() → sync sang ERP GL kế toán
     * 4. Lưu LogSyncData (SUCCESS/ERROR + thời gian)
     */
    @Transactional
    public void processSyncForPos(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        processSync(context, headerDTO, prevStatus, null);
        // flush+clear: đảm bảo JPA L1 cache không stale cho bước cancel tiếp theo (BOM cancel B3→B2→B1)
        entityManager.flush();
        entityManager.clear();
    }

    @Transactional
    public void processSyncForPos(
            RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
            Set<String> postableAccountCodes
    ) {
        processSync(context, headerDTO, prevStatus, postableAccountCodes);
        // flush+clear: đảm bảo JPA L1 cache không stale cho bước cancel tiếp theo (BOM cancel B3→B2→B1)
        entityManager.flush();
        entityManager.clear();
    }

    /**
     * Chỉ chạy calculation (ItemWarehouse, LotMaster...) — KHÔNG gọi syncErpGL.
     * Dùng cho luồng BOM: GL sync sẽ được fire sau khi toàn bộ TX kho commit (qua BomGLSyncEvent).
     */
    @Transactional
    public void processCalculationOnlyForPos(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        processCalculationOnlyForPos(context, headerDTO, prevStatus, null);
    }

    @Transactional
    public void processCalculationOnlyForPos(
            RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
            Set<String> postableAccountCodes
    ) {
        String transaction = headerDTO.getTransaction();
        String refType = headerDTO.getRefType();
        String code = headerDTO.getCode();

        Instant start = Instant.now();
        String method = "InvHeaderService.processCalculationOnlyForPos() ---> Type: " + transaction;
        LogSyncData logSyncData = LogSyncData.of(context, code, method, transaction, ApplicationConstants.LogSyncDataStatus.INIT.name());
        boolean hasError = false;
        AbstractCalculationHandler.SKIP_GL_SYNC.set(true);
        try {
            supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, headerDTO.getTransDate());

            validateApprovalPostingAccounts(
                    context, headerDTO, "InvHeaderService.processCalculationOnlyForPos",
                    postableAccountCodes);

            boolean isCancelDocument = ValidateUtils.isCancelDocument(transaction, refType);
            if (isCancelDocument) {
                DocumentHandler handler = getDocumentHandlerFactory().get(transaction);
                CancellationExecutionContext.withoutGl(
                        () -> handler.approved(context, List.of(headerDTO)));
            } else {
                getCalculationHandlerFactory().calculate(context, transaction, prevStatus, headerDTO, true);
            }
            // flush() đẩy pending JPA SQL xuống DB connection (vẫn trong TX, chưa commit).
            // clear() xóa JPA L1 cache để bước BOM tiếp theo (B2→B3) đọc lại fresh từ DB,
            // tránh trường hợp raw JDBC trong saveBatchAll() cập nhật item_warehouse nhưng
            // JPA vẫn trả entity cũ từ cache → dẫn đến lỗi "not_enough" ở bước GI tiếp theo.
            entityManager.flush();
            entityManager.clear();
        } catch (Exception e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logSyncData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(e.getMessage());
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));
            log.error("---> InvHeaderService.processCalculationOnlyForPos() ---> Error: {}", e.getMessage(), e);
            throw e;
        } finally {
            AbstractCalculationHandler.SKIP_GL_SYNC.remove();
            Instant end = Instant.now();
            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(ObjectUtils.isEmpty(context.getRequester()) ? "system" : context.getRequester());
            if (!hasError) {
                logSyncData.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }
            getLogSyncDataService().saveLog(logSyncData);
        }
    }

    private void processSync(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        processSync(context, headerDTO, prevStatus, null);
    }

    private void processSync(
            RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
            Set<String> preloadedPostableAccountCodes
    ) {
        String transaction = headerDTO.getTransaction();
        String refType = headerDTO.getRefType();
        boolean isCancelDocument = ValidateUtils.isCancelDocument(transaction, refType);
        String code = headerDTO.getCode();
        Long id = headerDTO.getId();

        // Xu ly luu log
        Instant start = Instant.now();
        String method = "InvHeaderService.finishRequest() ---> Type: " + transaction;
        LogSyncData logSyncData = LogSyncData.of(context, code, method, transaction, ApplicationConstants.LogSyncDataStatus.INIT.name());
        boolean hasError = false;
        try {
            // Kiem tra chan ky
            supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, headerDTO.getTransDate());

            Set<String> postableAccountCodes = validateApprovalPostingAccounts(
                    context, headerDTO, "InvHeaderService.processSync",
                    preloadedPostableAccountCodes);

            if (isCancelDocument) {
                DocumentHandler handler = getDocumentHandlerFactory().get(transaction);
                handler.approved(context, List.of(headerDTO));
            } else {
                // Suppress in-batch GL sync — updateStatus chưa commit khi saveBatchAll chạy.
                // syncErpGL (REQUIRES_NEW) mở connection mới → thấy status cũ → lỗi "chưa được duyệt".
                // Defer sang afterCommit để GL sync chạy sau khi TX commit thành công.
                AbstractCalculationHandler.SKIP_GL_SYNC.set(true);
                try {
                    getCalculationHandlerFactory().calculate(context, transaction, prevStatus, headerDTO, true);
                } finally {
                    AbstractCalculationHandler.SKIP_GL_SYNC.remove();
                }
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            StaticContextAccessor.getBean(IntegrationService.class)
                                    .syncErpGL(context, id, postableAccountCodes);
                        } catch (Exception e) {
                            log.error("---> processSync afterCommit GL sync FAILED. headerId={}: {}", id, e.getMessage());
                        }
                    }
                });
            }
        } catch (Exception e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logSyncData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(e.getMessage());
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));
            log.error("---> InvHeaderService.processSync() ---> Error: {}", e.getMessage(), e);
            // Phiếu hủy phải rollback và trả lỗi cho workflow; không được log rồi coi như duyệt thành công.
            if (isCancelDocument
                    || TransactionType.TRANSFER.getValue().equals(transaction)
                    || e instanceof BusinessException) {
                if (e instanceof RuntimeException runtimeException) throw runtimeException;
                throw new IllegalStateException("Inventory approval failed", e);
            }
        } finally {
            Instant end = Instant.now();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            if (!hasError) {
                logSyncData.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }
            // Luu du lieu
            getLogSyncDataService().saveLog(logSyncData);
        }
    }

    @Transactional
    public ImportResult importData(RequestContext context, ImportRequest request) {
        return getImportHandlerFactory().importData(context, request);
    }

    public InvHeader build(RequestContext context, InvHeaderDTO dto) {
        if (dto.getCode() == null) {
            String code = generateCode(context, dto);
            dto.setCode(code);
        }
        return InvHeader.of(context, dto);
    }

    private void validateTransaction(RequestContext context, InvHeader invHeader) {
        String trans = invHeader.getTransaction();
        String transType = invHeader.getTransType();
        Long cid = context.getCompanyId();
        Long headerId = invHeader.getId();

        // Dieu kien nhom
        boolean isGRorGI =
                TransactionType.GR.name().equals(trans) ||
                        TransactionType.GI.name().equals(trans);

        boolean isTransfer = TransactionType.TRANSFER.getValue().equals(trans);

        boolean isAdj =
                TransactionType.ADJ_IN.getValue().equals(transType) ||
                        TransactionType.ADJ_OUT.getValue().equals(transType);

        // GR, GI ---> Can co invTransaction
        if (isGRorGI) {
            List<InvTransaction> invTransactions = getInvTransactionService().findByHeaderId(context, headerId);
            if (ObjectUtils.isEmpty(invTransactions)) {
                throw new BusinessException(ValidationCode.inv_header_validate_required_transaction);
            }
            invTransactions.forEach(tx -> {
                if (ObjectUtils.isEmpty(tx.getItemId())
                        || ObjectUtils.isEmpty(tx.getSiteId())
                        || ObjectUtils.isEmpty(tx.getWarehouseId())) {
                    throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_code);
                }
            });
        }

        // TRANSFER ---> Can co lotTransaction
        if (isTransfer) {
            List<InvTransaction> invTransactions = getInvTransactionService()
                    .findByHeaderId(context, headerId);
            List<LotTransaction> transferTransactions;
            try (Stream<LotTransaction> stream = lotTransactionRepo
                    .findByCompanyIdAndInvHeaderId(cid, headerId)) {
                transferTransactions = stream.toList();
            }
            if (transferTransactions.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.inv_header_validate_required_transaction);
            }
            if (TransactionType.TRANSFER.getValue().equals(trans)) {
                if (invTransactions.isEmpty()) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_transaction);
                }
                Set<Long> transactionIds = invTransactions.stream()
                        .map(InvTransaction::getId)
                        .collect(Collectors.toSet());
                List<InvAccounting> accountingRows;
                try (Stream<InvAccounting> stream = getInvAccountingRepo()
                        .getInvAccounting(cid, transactionIds)) {
                    accountingRows = stream.toList();
                }
                TransferV2InvariantValidator.validatePersisted(
                        invTransactions,
                        transferTransactions,
                        accountingRows
                );
            }
        }

        // ADJ_IN, ADJ_OUT ---> Can co:
        //  - Co inv
        //  - Co lot
        //  - So ban ghi inv == So ban ghi lot
        if (isAdj) {
            if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(invHeader.getType())) {
                List<LotTransaction> lotTransactions = lotTransactionRepo
                        .findByCompanyIdAndInvHeaderId(cid, headerId)
                        .toList();

                if (ObjectUtils.isEmpty(lotTransactions)) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_lot_transaction
                    );
                }
            } else {
                List<InvTransaction> invTransactions = invTransactionRepo
                        .findByCompanyIdAndInvHeaderId(cid, headerId)
                        .toList();

                List<LotTransaction> lotTransactions = lotTransactionRepo
                        .findByCompanyIdAndInvHeaderId(cid, headerId)
                        .toList();

                if (ObjectUtils.isEmpty(invTransactions)) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_transaction
                    );
                }
                if (ObjectUtils.isEmpty(lotTransactions)) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_lot_transaction
                    );
                }
                if (invTransactions.size() != lotTransactions.size()) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_not_equals_transaction
                    );
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public List<InvHeaderBatch> export(RequestContext context, InvHeaderSearch search) {
        List<InvHeaderDTO> headerDTOs;
        Set<Long> ids = search.getIds();
        if (search.getIds() != null && !search.getIds().isEmpty()) {
            headerDTOs = repo.getByIds(context.getCompanyId(), search.getIds()).toList();
        } else {
            if (CompareUtil.compare(search.getStatusWork(), -1)) {
                headerDTOs = repo.searchAll(
                        context.getCompanyId(), context.getRequester(), search.getKeyword(),
                        search.getTransactions(), search.getTranTypes(), search.getCreators(),
                        search.getFromDocumentDate(), search.getToDocumentDate(),
                        search.getCheckFromDate(), search.getCheckToDate(),
                        search.getStatuses()
                ).stream().map(InvHeaderProjection::toDTO).toList();
            } else {
                headerDTOs = repo.searchWithTask(
                        context.getCompanyId(), context.getRequester(), search.getKeyword(),
                        search.getTransactions(), search.getTranTypes(), search.getCreators(),
                        search.getFromDocumentDate(), search.getToDocumentDate(),
                        search.getCheckFromDate(), search.getCheckToDate(),
                        search.getStatuses(), search.getStatusWork()
                ).stream().map(InvHeaderProjection::toDTO).toList();
            }
            if (ObjectUtils.isNotEmpty(headerDTOs)) {
                ids = new HashSet<>(headerDTOs.stream().map(InvHeaderDTO::getId).toList());
            }
        }
        if (ObjectUtils.isNotEmpty(headerDTOs)) {
            headerDTOs.forEach(this::enrichWorkflowConfig);
        }
        Map<Long, List<ItemTransactionResponse>> items = getItemTransactionService().getByHeaders(context, ids);
        return InvHeaderBatch.of(headerDTOs, items);
    }

    private void validate(RequestContext context, InvHeaderDTO dto, InvHeader entity, boolean isUpdate) {
        if (dto == null) {
            throw new BusinessException(ValidationCode.request_required);
        }
        validateRequired(context, dto.getTransCode(), dto.getNullableTransDate(), dto.getDocumentDate(), dto.getCurrency(), dto.getPeriod(), dto.getInvoiceNo());

        if (isUpdate) {
            if (!Objects.equals(dto.getCode(), entity.getCode())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_code);
            }
            if (!Objects.equals(dto.getTransCode(), entity.getTransCode())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_trans_code);
            }
        }
    }

    private void validate(RequestContext context, InvHeader entity) {
        validateRequired(context, entity.getTransCode(), entity.getTransDate(), entity.getDocumentDate(), entity.getCurrency(), entity.getPeriod(), entity.getInvoiceNo());
    }

    private void validateRequired(RequestContext context, Object transCode, Object transDate, Object documentDate, Object currency, Object period, Object invoiceNo) {
        if (ObjectUtils.isEmpty(transCode)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_trans_code);
        }

        // String transaction = transCode.toString().split("-")[0];

        /*Set<String> allowedTransactions = Set.of(
                TransactionType.GI.name(),
                TransactionType.GR.name()
        );*/

        /*if (allowedTransactions.contains(transaction)) {
            if (ObjectUtils.isEmpty(siteId)) {
                throw new BusinessException(ValidationCode.inv_header_validate_required_site_code);
            }

            // Kiem tra ton tai SiteId
            siteService.findById(context, Long.valueOf(siteId.toString()));
        }*/

        if (ObjectUtils.isEmpty(transDate)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_trans_date);
        }
        if (ObjectUtils.isEmpty(documentDate)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_document_date);
        }
        if (ObjectUtils.isEmpty(currency)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_currency);
        }
        if (ObjectUtils.isEmpty(period)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_period);
        }
        if (ObjectUtils.isNotEmpty(invoiceNo) && invoiceNo.toString().length() > 255) {
            throw new BusinessException(ValidationCode.inv_header_validate_max_length_invoice_no);
        }
    }

    private void validateAndBindTransactionType(RequestContext context, InvHeaderDTO dto) {
        TransactionTypeDTO typeDTO = transactionTypeSharedService.getByCode(
                context.getCompanyId(),
                context.getRequester(),
                dto.getTransCode()
        );

        if (ObjectUtils.isEmpty(typeDTO)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction_type);
        }

        String type = typeDTO.getType();
        if (StringUtils.isBlank(type)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_trans_code);
        }

        dto.setTransType(type);
        // Contract điều chuyển V1 đã ngừng hỗ trợ. lotTransactions vẫn tồn tại
        // trên DTO để đọc lịch sử, nhưng không được dùng làm command tạo/cập nhật.
        boolean legacyTransaction = TransactionType.TRN.getValue()
                .equalsIgnoreCase(dto.getTransaction());
        boolean legacyDetails = type.toUpperCase(Locale.ROOT)
                .startsWith(TransactionType.TRN.getValue())
                && ObjectUtils.isNotEmpty(dto.getLotTransactions());
        if (legacyTransaction || legacyDetails) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_legacy_transfer_not_supported);
        }
    }

    /** TRN chỉ còn được đọc cho lịch sử; mọi command mới phải dùng TRANSFER V2. */
    private void rejectLegacyTransfer(String transaction) {
        if (TransactionType.TRN.getValue().equalsIgnoreCase(transaction)) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_legacy_transfer_not_supported);
        }
    }

    public BigDecimal calculateTotalAmount(List<LotTransactionDTO> dtos) {
        if (ObjectUtils.isEmpty(dtos)) {
            return BigDecimal.ZERO;
        }

        return dtos.stream()
                .filter(Objects::nonNull)
                .map(dto -> {
                    BigDecimal qty = Optional.ofNullable(dto.getQuantity())
                            .orElse(BigDecimal.ZERO)
                            .abs();

                    BigDecimal unitCost = Optional.ofNullable(dto.getUnitCost())
                            .orElse(BigDecimal.ZERO);

                    return qty.multiply(unitCost);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                null,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType()),
                dto.getTransDate()
        );
    }

    public String generateCancelCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                "cancel",
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType()),
                dto.getTransDate()
        );
    }

    public String generateRepostCode(RequestContext context, String transactionType) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                "repost",
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), transactionType),
                Instant.now()
        );
    }

    public String generateDocumentNo(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                "document_no",
                Map.of(ApplicationConstants.GenCodeType.INV.getValue(), dto.getTransaction()),
                dto.getTransDate()
        );
    }

    @Transactional(readOnly = true)
    public InvHeader findByInvoiceNo(RequestContext context, String invoiceNo) {
        List<InvHeader> invHeaders =
                repo.findByCompanyIdAndInvoiceNoAndStatus(context.getCompanyId(), invoiceNo, ApplicationConstants.STATUS_ACTIVE).orElse(new ArrayList<>());
        if (invHeaders.isEmpty()) {
            return new InvHeader();
        }
        return invHeaders.getFirst();
    }

    private void validateProcessSave(InvHeader invHeader) {
        // Chi xoa duoc khi Header o trang thai MOI
        if (!Objects.equals(invHeader.getStatus(), STATUS_NEW)) {
            throw new BusinessException("STATE NEW ONLY");
        }

        boolean isCancelDocument = ValidateUtils.isCancelDocument(invHeader.getTransaction(), invHeader.getRefType());
        if (isCancelDocument) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_cancel_document);
        }
    }
}
