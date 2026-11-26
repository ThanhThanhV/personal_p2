package com.xdp.inv.service;

import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.projection.InvHeaderProjection;
import com.xdp.inv.dto.request.GoodsIssueTransactionSearch;
import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.InvResponse;
import com.xdp.inv.dto.response.InvResponseV2;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.dto.response.TransferV2DetailResponse;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.import_data.ImportHandlerFactory;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.material.ProductionMaterialImportValidator;
import com.xdp.inv.handler.import_data.product.ProductionProductImportValidator;
import com.xdp.inv.handler.transaction.TransactionProcessor;
import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.external.ExecuteMdService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.InventoryTransactionTime;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowResources;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowHandler;
import com.xdp.inv.utils.NumberToWordsUtil;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.EmployeeSharedService;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.rejectLegacyTransfer;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.validateRequired;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_NEW;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderService {

    // Mã tạm cho header khi chạy thử validateV2 - bản ghi luôn bị rollback. inv_header.code chỉ dài
    // 30 ký tự (InvHeader @Column length = 30) nên mã tạm = tiền tố + phần hex UUID cắt cho vừa
    static final String DRY_RUN_CODE_PREFIX = "DRY";
    static final int INV_HEADER_CODE_MAX_LENGTH = 30;

    @PersistenceContext
    EntityManager entityManager;

    final InvHeaderWorkflowHandler headerWorkflowHandler;
    final InvHeaderExecutionService executionService;
    final InvHeaderPostingService postingService;
    final InvHeaderWorkflowResources workflowResources;
    final InvHeaderRepo repo;
    final MdInventoryCatalog mdCatalog;
    final InvHeaderWriter headerWriter;
    final InvTransactionRepo invTransactionRepo;
    final LotTransactionRepo lotTransactionRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final TransactionTypeMappingService transactionTypeMappingService;
    // final SiteService siteService;
    // final WorkflowConfigService workflowConfigService;
    final SupportService supportService;
    final UnitSharedService unitSharedService;
    final TransactionTypeSharedService transactionTypeSharedService;
    final RedisLockService redisLockService;
    final TransactionTemplate transactionTemplate;
    final SerialFacade serialFacade;
    final ProductionMaterialImportValidator productionMaterialImportValidator;
    final ProductionProductImportValidator productionProductImportValidator;
    final PrdInvRefService prdInvRefService;
    final AdjustAuditTransactionBusiness adjustAuditTransactionBusiness;
    final GrPoRefService grPoRefs;
    final ReceiptExpiryService receiptExpiryService;
    final ExecuteMdService executeMdService;
    final EmployeeSharedService employeeSharedService;
    final GiDoReferenceService giDoReferences;

    private ImportHandlerFactory getImportHandlerFactory() {
        return StaticContextAccessor.getBean(ImportHandlerFactory.class);
    }

    protected TransactionProcessor getTransactionProcessor() {
        return StaticContextAccessor.getBean(TransactionProcessor.class);
    }

    private DocumentHandlerFactory getDocumentHandlerFactory() {
        return StaticContextAccessor.getBean(DocumentHandlerFactory.class);
    }

    private InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    private LotTransactionService getLotTransactionService() {
        return StaticContextAccessor.getBean(LotTransactionService.class);
    }

    private StockLimitService getStockLimitService() {
        return StaticContextAccessor.getBean(StockLimitService.class);
    }

    private InvTransactionService getItemTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    private ItemWarehouseService getItemWarehouseService() {
        return StaticContextAccessor.getBean(ItemWarehouseService.class);
    }

    Set<String> validateApprovalPostingAccounts(RequestContext context, InvHeaderDTO headerDTO, String source) {
        return postingService.validateApprovalPostingAccounts(context, headerDTO, source);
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
        normalizeTransactionTime(dto, dto.getTransType());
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
        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        return headerWriter.insert(context, entity);
    }

    @Transactional
    public InvResponse createV2(RequestContext context, InvRequest request) {
        return createV2Internal(context, request, false);
    }

    /**
     * Chạy thử createV2 để hệ thống khác (vd mrp-service lập phiếu yêu cầu nhập/xuất kho) kiểm tra
     * trước đúng bộ validate tạo chứng từ: header, loại giao dịch, từng dòng theo handler, serial.
     * Không sinh mã / số chứng từ (dùng mã tạm) và đánh dấu rollback cả transaction nên không lưu gì.
     * Truyền item.showError = true để nhận lỗi theo checkId từng dòng thay vì exception.
     */
    @Transactional
    public InvResponse validateV2(RequestContext context, InvRequest request) {
        try {
            InvResponse response = createV2Internal(context, request, true);
            // Bản ghi đã rollback - không trả id / mã tạm cho bên gọi
            if (response.getHeader() != null) {
                response.getHeader().setId(null);
                response.getHeader().setCode(null);
                response.getHeader().setDocumentNo(null);
            }
            return response;
        } finally {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }

    private InvResponse createV2Internal(RequestContext context, InvRequest request, boolean dryRun) {
        if (ObjectUtils.isEmpty(request) || ObjectUtils.isEmpty(request.getHeader())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        InvHeaderDTO dto = request.getHeader();
        if (ObjectUtils.isNotEmpty(request.getSerials()) && ObjectUtils.isEmpty(dto.getSerials())) {
            dto.setSerials(request.getSerials());
        }
        UnitInfo unitInfo = unitSharedService.getUnitBaseInfo(context.getCompanyId());
        dto.setCurrency(ObjectUtils.isNotEmpty(unitInfo) ? unitInfo.getCode() : "VND");
        dto.setExchangeRate(BigDecimal.ONE);
        dto.init(context);
        // Validate du lieu
        validate(context, dto, null, false);
        validateAndBindTransactionType(context, dto);
        normalizeTransactionTime(dto, dto.getTransType());
        checkExists(context, dto);

        Map<Long, List<InfoMessageDTO>> auditErrors =
                AdjustAuditTransactionBusiness.isAudit(dto.getType(), dto.getTransType())
                        ? adjustAuditTransactionBusiness.prepare(context, request, null) : Map.of();
        if (!auditErrors.isEmpty()) {
            return rollbackRowValidation(dto, auditErrors);
        }

        InvHeader header = InvHeader.of(context, dto);
        if (dryRun) {
            // Chạy thử: không tiêu số thứ tự sinh mã (SupportService), mã tạm duy nhất vì sẽ rollback
            String dryRunCode = DRY_RUN_CODE_PREFIX + UUID.randomUUID().toString().replace("-", "")
                    .substring(0, INV_HEADER_CODE_MAX_LENGTH - DRY_RUN_CODE_PREFIX.length());
            header.setDocumentNo(dryRunCode);
            header.setCode(dryRunCode);
        } else {
            header.setDocumentNo(generateDocumentNo(context, dto));
            header.setCode(generateCode(context, dto));
        }

        // Xu ly tao cac danh sach lot transaction neu co
        /*if (ObjectUtils.isNotEmpty(dto.getLotTransactionDTOs())) {
            List<LotTransactionDTO> resultDTOs = getLotTransactionService().processSaveByAdjust(
                    context, header, dto.getLotTransactionDTOs());
            BigDecimal totalAmount = calculateTotalAmount(resultDTOs);
            header.setTotalAmount(totalAmount);
        }*/

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, header);

        // Validate from processSave
        validateProcessSave(header);

        String transType = dto.getTransType().toUpperCase(Locale.ROOT);

        Map<Long, List<InfoMessageDTO>> infoMessages = processV2Details(context, header, transType, request);

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            // showError trả dữ liệu lỗi thay vì throw, nên phải đánh dấu rollback rõ ràng.
            // Không để mapping/chi tiết đã xử lý trước lỗi được commit hoặc tiếp tục tạo header/serial.
            return rollbackRowValidation(dto, infoMessages);
        }

        dto.setId(header.getId());
        // Trả mã / số chứng từ vừa sinh để bên gọi (vd mrp-service) lưu tham chiếu chứng từ kho
        dto.setCode(header.getCode());
        dto.setDocumentNo(header.getDocumentNo());
        dto.setRequestSourceType(header.getRequestSourceType());
        dto.setRefType(header.getRefType());
        if (request.getItem() != null) {
            dto.setTransactions(request.getItem().getTransactions());
        }

        receiptExpiryService.validateDraft(context, header, Boolean.TRUE.equals(dto.getRefreshExpiryPolicy()), false);

        // Chi tiết đã chốt tổng tiền; header chỉ INSERT một lần với dữ liệu cuối.
        headerWriter.insert(context, header);
        dto.setTotalAmount(header.getTotalAmount());
        serialFacade.create(context, dto);

        InvResponse response = new InvResponse().buildInfoResponse(dto, infoMessages);
        response.setStockLimit(header.getStockLimit());
        return response;
    }

    /**
     * Tạo phiếu hủy (cancel document) và approve ngay — dùng cho luồng POS cancel.
     * Sau khi create, tự động approve để đảo ngược tồn kho (LotMaster, ItemWarehouse, ItemSite).
     */
    @Transactional
    public void createAndApproveCancelDocumentForPos(RequestContext context, InvHeader originalHeader) {
        InvHeaderDTO source = InvHeaderWriter.toDTO(originalHeader, false);
        List<InvHeaderDTO> cancels = getDocumentHandlerFactory().get(originalHeader.getTransaction())
                .createAndApprove(context, List.of(source));
        prdInvRefService.recordApproved(context, cancels.getFirst());
        // BOM hủy theo B3 → B2 → B1: bước kế tiếp phải thấy tồn/serial vừa đảo.
        entityManager.flush();
        entityManager.clear();
    }

    @Transactional
    public InvHeader prepareInvHeaderForPos(RequestContext context,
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
        if (ObjectUtils.isEmpty(headerDTO.getDocumentNo())) {
            header.setDocumentNo(generateDocumentNo(context, headerDTO));
        } else {
            header.setDocumentNo(headerDTO.getDocumentNo());
        }
        headerDTO.setDocumentNo(header.getDocumentNo());
        // Restore status mà caller đã set trước init() (InvHeader.of và init() đều hardcode STATUS_NEW)
        if (callerStatus != null) {
            header.setStatus(callerStatus);
        }

        // Kiểm tra kỳ kế toán mở
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, header.getTransDate());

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
            log.info("---> InvHeaderService.prepareInvHeaderForPos() ---> Transactions saved. headerId={}, msgs={}",
                    header.getId(), infoMessages.size());
        }

        // POS còn ghi sổ ngay sau đây: trả snapshot, chưa INSERT đầu phiếu tạm.
        headerDTO.setId(header.getId());
        headerDTO.setNew(true);
        return header;
    }

    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderDTO dto) {
        InvHeader entity = findByIdInternal(context, id);
        rejectLegacyTransfer(entity.getTransaction());
        validate(context, dto, entity, true);
        normalizeTransactionTime(dto, entity.getTransType());

        // Cap nhap Site
        // updateSite(context, entity, dto.getSiteCode(), dto.getToSiteId());

        if (TransactionType.GR_PO.getValue().equals(entity.getTransType())) {
            grPoRefs.preserveOrigin(entity);
        }
        entity.update(context, dto);
        receiptExpiryService.validateDraft(context, entity, Boolean.TRUE.equals(dto.getRefreshExpiryPolicy()), false);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context, dto));
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, entity.getTransDate());

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        if (giDoReferences.supportsDoReference(context, entity)) {
            giDoReferences.validateDoReference(context, entity);
        }

        return headerWriter.update(context, entity);
    }

    @Transactional
    public InvResponse updateV2(RequestContext context, Long id, InvRequest request) {
        if (request == null || request.getHeader() == null || id == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        InvHeaderDTO dto = request.getHeader();
        if (ObjectUtils.isNotEmpty(request.getSerials()) && ObjectUtils.isEmpty(dto.getSerials())) {
            dto.setSerials(request.getSerials());
        }
        InvHeader entity = findByIdInternal(context, id);
        if (AdjustAuditTransactionBusiness.isAudit(entity.getType(), entity.getTransaction())
                || ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(dto.getType())) {
            if (adjustAuditTransactionBusiness != null) {
                adjustAuditTransactionBusiness.lockDocument(context, id);
                entity = findByIdInternal(context, id);
            }
        }
        rejectLegacyTransfer(entity.getTransaction());
        validate(context, dto, entity, true);
        validateAndBindTransactionType(context, dto);
        normalizeTransactionTime(dto, dto.getTransType());
        Map<Long, List<InfoMessageDTO>> auditErrors =
                AdjustAuditTransactionBusiness.isAudit(dto.getType(), dto.getTransType())
                        ? adjustAuditTransactionBusiness.prepare(context, request, entity) : Map.of();
        if (!auditErrors.isEmpty()) {
            return rollbackRowValidation(dto, auditErrors);
        }
        // Validate from processSave
        validateProcessSave(entity);

        // Cap nhap Site
        // updateSite(context, entity, dto.getSiteCode(), dto.getToSiteId());

        if (TransactionType.GR_PO.getValue().equals(entity.getTransType())) {
            grPoRefs.preserveOrigin(entity);
        }
        entity.update(context, dto);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context, dto));
        }

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        String transType = dto.getTransType().toUpperCase(Locale.ROOT);
        Map<Long, List<InfoMessageDTO>> infoMessages = processV2Details(context, entity, transType, request);

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            // Entity/mapping có thể đã thay đổi trong transaction; trả lỗi theo dòng vẫn phải rollback toàn phiếu.
            return rollbackRowValidation(dto, infoMessages);
        }

        lotTransactionRepo.flush();
        dto.setId(entity.getId());
        dto.setRequestSourceType(entity.getRequestSourceType());
        dto.setRefType(entity.getRefType());
        dto.setTransaction(entity.getTransaction());
        if (request.getItem() != null) {
            dto.setTransactions(request.getItem().getTransactions());
        }
        receiptExpiryService.validateDraft(context, entity, Boolean.TRUE.equals(dto.getRefreshExpiryPolicy()), false);

        if (!hasDetailWork(request.getItem())) {
            getStockLimitService().validateDocument(context, entity);
        }

        // Lưu riêng header vẫn phải tái kiểm dữ liệu DO/SO hiện tại của toàn bộ dòng đã lưu.
        if (giDoReferences.supportsDoReference(context, entity) && !hasDetailWork(request.getItem())) {
            giDoReferences.validateDoReference(context, entity);
        }

        headerWriter.update(context, entity);
        if (!hasDetailWork(request.getItem())) {
            getStockLimitService().record(context, entity, StockLimitHistoryCustomRepo.SAVE);
        }
        dto.setTotalAmount(entity.getTotalAmount());
        serialFacade.update(context, dto);
        InvResponse response = new InvResponse().buildInfoResponse(dto, infoMessages);
        response.setStockLimit(entity.getStockLimit());
        return response;
    }

    /**
     * Dùng trong ranh giới @Transactional của create/update V2: lỗi thu thập phải có cùng tính nguyên tử
     * như BusinessException. Giữ nguyên checkId/message cho UI và dừng trước mọi lần chốt header/serial.
     */
    private InvResponse rollbackRowValidation(InvHeaderDTO dto, Map<Long, List<InfoMessageDTO>> errors) {
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        return new InvResponse().buildInfoResponse(dto, errors);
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
        if (Boolean.TRUE.equals(request.getHeader().getRefreshExpiryPolicy()) && item.getTransactions() != null) {
            item.getTransactions().forEach(line -> line.setRefreshExpiryPolicy(true));
        }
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
                || giDoReferences.supportsDoReference(entity)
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

        if (invTransactions.isEmpty()) {
            return;
        }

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
        if (lotTransactions.isEmpty()) {
            return;
        }
        lotTransactionRepo.deleteAll(lotTransactions);
    }

    private void restoreAndDeleteLotTransactions(RequestContext context, InvHeader entity) {
        List<LotTransaction> lotTransactions = getLotTransactions(context, entity);
        if (lotTransactions.isEmpty()) {
            return;
        }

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
                .orElseGet(() -> {
                    ItemDTO item = mdCatalog.itemsByIds(context, Set.of(lotMaster.getItemId()))
                            .get(lotMaster.getItemId());
                    if (item == null) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
                    }
                    return item.getPricingMethod();
                });
        InvTransaction transaction = InvTransaction.cloneForLot(
                context, header, lotMaster, pricingMethod);

        invTransactionRepo.save(transaction);
        invTransactionRepo.flush();

        // Gan lai cho Lot
        lotMaster.setInvHeaderId(header.getId());
        lotMaster.setInvTransactionId(transaction.getId());

        return headerWriter.insert(context, header);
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
        headerWriter.snapshot(header);
        headerWriter.calculateTotal(context, header);
        headerWriter.update(context, header);
    }

    /**
     * Điểm chốt của API lô cũ: caller đã tính tổng và flush chi tiết, không tính lại bằng dòng hàng.
     */
    @Transactional
    public void writeFinalHeader(RequestContext context, InvHeader header) {
        headerWriter.update(context, header);
    }

    @Transactional
    public void updateTotalAmountByLotTrans(RequestContext context, Long headerId) {
        updateTotalAmountByLotTrans(context, headerId, "#", Set.of(-1L));
    }

    @Transactional
    public void updateTotalAmountByLotTrans(RequestContext context, Long headerId, String refType,
                                            Set<Long> ignoreIds) {
        InvHeader header = findByIdInternal(context, headerId);
        header.setTotalAmount(headerWriter.lotTotal(context, headerId, refType, ignoreIds));
        headerWriter.update(context, header);
    }

    @Transactional
    public InvHeader disable(RequestContext context, Long id) {
        InvHeader header = findByIdInternal(context, id);
        if (Objects.equals(header.getStatus(), ApplicationConstants.STATUS_NEW)) {
            cancelSerialDraft(context, header);
        }
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public InvHeader changeStatus(RequestContext context, Long id, Integer status) {
        InvHeader invHeader = findByIdInternal(context, id);
        invHeader.changeStatus(context, status);
        return headerWriter.update(context, invHeader);
    }

    @Transactional
    public InvHeader enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public InvHeader findById(RequestContext context, Long id) {
        return findByIdInternal(context, id);
    }

    // Dùng cho các luồng đã có TransactionTemplate/@Transactional bao ngoài.
    // Không gọi lại public method qua self-invocation vì Spring proxy sẽ bị bỏ qua.
    private InvHeader findByIdInternal(RequestContext context, Long id) {
        InvHeader header = repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
        headerWriter.snapshot(header);
        return header;
    }

    @Transactional(readOnly = true)
    public InvResponseV2 findByIdV2(RequestContext context, Long id) {
        InvResponseV2 response = new InvResponseV2();
        InvHeader header = repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
        List<ItemTransactionResponse> items = getItemTransactionService().findByInvHeader(context, header.getId())
                .stream().map(row -> (ItemTransactionResponse) row).toList();
        response.setHeader(header);
        response.setItems(items);
        return response;
    }

    @Transactional(readOnly = true)
    public TransferV2DetailResponse findTransferDetail(RequestContext context, Long id) {
        InvHeaderDTO header = getByIdInternal(context, id);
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
    public InvHeaderDTO getById(RequestContext context, Long id) {
        return getByIdInternal(context, id);
    }

    // CRUD/query nội bộ dùng transaction của caller; workflow đọc qua InvHeaderDocumentReader.
    private InvHeaderDTO getByIdInternal(RequestContext context, Long id) {
        return repo.getById(context.getCompanyId(), id)
                .map(this::enrichWorkflowConfig)
                .orElseThrow(() -> new EntityNotFoundException(InvHeaderDTO.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<InvHeaderDTO> getByIds(RequestContext context, Set<Long> ids) {
        return repo.getByIds(context.getCompanyId(), ids)
                .map(this::enrichWorkflowConfig);
    }

    /**
     * Danh sách phiếu xuất kho (GI) có ngày chứng từ trong khoảng [fromDate, toDate], mỗi phiếu kèm
     * các dòng giao dịch chứa item cần lọc. Thứ tự phiếu theo ngày chứng từ, mã phiếu.
     */
    @Transactional(readOnly = true)
    public List<InvHeaderDTO> findGoodsIssuesWithTransactions(RequestContext context,
                                                              GoodsIssueTransactionSearch search) {
        if (search.getFromDate().isAfter(search.getToDate())) {
            return List.of();
        }
        Set<Long> itemIds = ObjectUtils.isEmpty(search.getItemIds()) ? Set.of(-1L) : search.getItemIds();
        Set<Integer> statuses = ObjectUtils.isEmpty(search.getStatuses()) ? Set.of(-1) : search.getStatuses();

        Map<Long, List<InvTransactionDTO>> transactionsByHeader;
        try (Stream<InvTransactionDTO> stream = mdCatalog.readCatalogRows(context, invTransactionRepo.findGoodsIssueTransactions(
                context.getCompanyId(), TransactionType.GI.getValue(),
                search.getFromDate(), search.getToDate(), itemIds, statuses)).stream()) {
            transactionsByHeader = stream.collect(Collectors.groupingBy(
                    InvTransactionDTO::getInvHeaderId, LinkedHashMap::new, Collectors.toList()));
        }
        if (transactionsByHeader.isEmpty()) {
            return List.of();
        }

        Map<Long, InvHeaderDTO> headers = new HashMap<>();
        List<Long> headerIds = new ArrayList<>(transactionsByHeader.keySet());
        for (int i = 0; i < headerIds.size(); i += 1000) {
            Set<Long> chunk = new HashSet<>(headerIds.subList(i, Math.min(i + 1000, headerIds.size())));
            try (Stream<InvHeaderDTO> stream = getByIds(context, chunk)) {
                stream.forEach(header -> headers.put(header.getId(), header));
            }
        }

        return transactionsByHeader.entrySet().stream()
                .map(entry -> {
                    InvHeaderDTO header = headers.get(entry.getKey());
                    if (header != null) {
                        header.setTransactions(entry.getValue());
                    }
                    return header;
                })
                .filter(Objects::nonNull)
                .toList();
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
        boolean hasDetailFilter = search.hasDetailFilter();
        Set<Long> siteIds = search.getDetailSiteIds();
        Set<Long> warehouseIds = search.getDetailWarehouseIds();
        Set<Long> itemCodeIds = search.getDetailItemCodeIds();
        Set<String> itemCodes = search.getDetailItemCodes();
        Set<Long> resolvedItemIds = itemCodes.contains("#") ? Set.of(-1L) : mdCatalog.itemIdsByCodes(context, itemCodes);
        if (CompareUtil.compare(search.getStatusWork(), -1)) {
            return repo.searchAll(
                    context.getCompanyId(), context.getRequester(), search.getKeyword(),
                    search.getTransactions(), search.getTranTypes(), search.getCreators(),
                    search.getFromDocumentDate(), search.getToDocumentDate(),
                    search.getCheckFromDate(), search.getCheckToDate(),
                    search.getStatuses(), hasDetailFilter, siteIds, warehouseIds, itemCodeIds, resolvedItemIds,
                    mdCatalog.readAllSiteIds(context, repo.findReadSiteIds(context.getCompanyId(), search.getTransactions())), pageable
            ).map(InvHeaderProjection::toDTO).map(this::enrichWorkflowConfig);
        }
        return repo.searchWithTask(
                context.getCompanyId(), context.getRequester(), search.getKeyword(),
                search.getTransactions(), search.getTranTypes(), search.getCreators(),
                search.getFromDocumentDate(), search.getToDocumentDate(),
                search.getCheckFromDate(), search.getCheckToDate(),
                search.getStatuses(), search.getStatusWork(), hasDetailFilter, siteIds, warehouseIds, itemCodeIds,
                resolvedItemIds, pageable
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

        return repo.countTaskSummary(context.getCompanyId(), context.getRequester(), transactions,
                mdCatalog.readAllSiteIds(context, repo.findReadSiteIds(context.getCompanyId(), transactions)));
    }

    /**
     * Chỉ tính snapshot còn lại; API lô ghi header sau khi xóa/sửa và flush chi tiết.
     */
    @Transactional(readOnly = true)
    public void calculateTotalAmountByLotTrans(RequestContext context, InvHeader header,
                                               Set<Long> ignoreTransactionIds) {
        if (ObjectUtils.isEmpty(header)) {
            return;
        }
        headerWriter.snapshot(header);

        try (Stream<LotTransaction> rows = lotTransactionRepo.getLotTransactionBy(
                context.getCompanyId(), header.getId(), ignoreTransactionIds)) {
            header.setTotalAmount(rows.map(item -> {
                BigDecimal quantity = Optional.ofNullable(item.getQuantity()).orElse(BigDecimal.ZERO);
                BigDecimal unitCost = Optional.ofNullable(item.getUnitCost()).orElse(BigDecimal.ZERO);
                return quantity.multiply(unitCost);
            }).reduce(BigDecimal.ZERO, BigDecimal::add));
        }
    }

    public InvHeader startRequest(RequestContext context, Long id) {
        return headerWorkflowHandler.start(context, id);
    }

    public InvHeader cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        return headerWorkflowHandler.cancel(context, status, request);
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        headerWorkflowHandler.finish(context, status, request);
    }

    public boolean postReleasedTransferIfReady(RequestContext context, Long id) {
        return executionService.postReleasedTransferIfReady(context, id);
    }

    public boolean postReleasedGoodsIssueIfReady(RequestContext context, Long id) {
        return executionService.postReleasedGoodsIssueIfReady(context, id);
    }

    /**
     * Giữ transaction POS/BOM của caller; posting service dùng chung luồng ghi sổ.
     */
    @Transactional
    public void processSyncForPos(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        postingService.postForPos(context, headerDTO, prevStatus, null);
    }

    @Transactional
    public void processSyncForPos(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
                                  Set<String> postableAccountCodes) {
        postingService.postForPos(context, headerDTO, prevStatus, postableAccountCodes);
    }

    @Transactional
    public void processCalculationOnlyForPos(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        postingService.calculateOnlyForPos(context, headerDTO, prevStatus, null);
    }

    @Transactional
    public void processCalculationOnlyForPos(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
                                             Set<String> postableAccountCodes) {
        postingService.calculateOnlyForPos(context, headerDTO, prevStatus, postableAccountCodes);
    }

    public ImportResult importData(RequestContext context, ImportRequest request) {
        Supplier<ImportResult> importAction = () -> transactionTemplate.execute(status -> {
            ImportResult result = getImportHandlerFactory().importData(context, request);
            if (!result.isSuccess()) {
                status.setRollbackOnly();
            }
            return result;
        });
        if (!isProductionImport(request)) {
            return importAction.get();
        }

        // Import Excel chi bat buoc ma LSX. Resolve ID truoc khi tao khoa de
        // request import cung dung production-order lock voi luong nhap tay.
        if (TransactionType.GR_PROD.getValue().equalsIgnoreCase(request.getType())) {
            productionProductImportValidator.resolveProductionOrderIdsForLocking(
                    context, request.getHeaders());
        } else {
            productionMaterialImportValidator.resolveProductionOrderIdsForLocking(
                    context, request.getHeaders());
        }
        List<String> lockKeys = productionOrderImportLockKeys(context, request);
        if (lockKeys.isEmpty()) {
            return importAction.get();
        }
        return redisLockService.executeMultiLock(
                lockKeys,
                importAction,
                2,
                100
        );
    }

    private boolean isProductionImport(ImportRequest request) {
        if (request == null || request.getType() == null) {
            return false;
        }
        return TransactionType.GI_MATERIAL.getValue().equalsIgnoreCase(request.getType())
                || TransactionType.GR_MATERIAL.getValue().equalsIgnoreCase(request.getType())
                || TransactionType.GR_PROD.getValue().equalsIgnoreCase(request.getType());
    }

    // Redis lock bao tron transaction import cua tat ca production order trong batch.
    private List<String> productionOrderImportLockKeys(
            RequestContext context,
            ImportRequest request
    ) {
        if (request == null || request.getHeaders() == null) {
            return List.of();
        }
        return request.getHeaders().stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getPrdOrdId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .map(orderId -> RedisLockService.LockKeyBuilder.productionOrder(
                        context.getCompanyId(), orderId))
                .toList();
    }

    public InvHeader build(RequestContext context, InvHeaderDTO dto) {
        if (dto.getCode() == null) {
            String code = generateCode(context, dto);
            dto.setCode(code);
        }
        return InvHeader.of(context, dto);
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
                        search.getStatuses(),
                        mdCatalog.readAllSiteIds(context, repo.findReadSiteIds(context.getCompanyId(), search.getTransactions()))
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
        validateRequired(context, dto.getTransCode(), dto.getNullableTransDate(), dto.getDocumentDate(),
                dto.getCurrency(), dto.getPeriod(), dto.getInvoiceNo());
        if (ApplicationConstants.InventoryRequestSource.fromCode(dto.getRequestSourceType()) == null) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_invalid_request_source_type,
                    dto.getRequestSourceType());
        }

        if (isUpdate) {
            if (!Objects.equals(dto.getCode(), entity.getCode())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_code);
            }
            if (!Objects.equals(dto.getTransCode(), entity.getTransCode())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_trans_code);
            }
        }
    }

    private static void normalizeTransactionTime(InvHeaderDTO dto, String transactionType) {
        Instant requested = dto.getNullableTransDate();
        if (requested != null) {
            // Loại đã xác thực quyết định ghép giờ; ảnh kiểm tồn và ảnh lưu dùng cùng Instant.
            dto.setTransDate(InventoryTransactionTime.fillMidnight(requested, Instant.now(), transactionType));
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
                repo.findByCompanyIdAndInvoiceNoAndStatus(context.getCompanyId(), invoiceNo,
                        ApplicationConstants.STATUS_ACTIVE).orElse(new ArrayList<>());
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

    private void createSerial(RequestContext context, InvHeader invHeader) {
        serialFacade.create(context, invHeader);
    }

    private void updateSerial(RequestContext context, InvHeader invHeader) {
        serialFacade.update(context, invHeader);
    }

    private void cancelSerialDraft(RequestContext context, InvHeader header) {
        workflowResources.cancelSerialDraft(context, header);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> actionAttachment(Long cid, String uid, Map<String, Object> payload) {
        Long rootId = MapUtils.getLong(payload, "rootId", 0L);
        if (CompareUtil.compare(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }
        InvHeader header = repo.findByCompanyIdAndId(cid, rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, rootId));

        List<ItemTransactionResponseDTO> details = getInvTransactionService().getInvHeaderByList(
                RequestContext.of(cid, uid), rootId, BasicSearch.builder().keyword("#").status(-1).build());
        getInvTransactionService().enrichPoQuantity(RequestContext.of(cid, uid), header.getCode(), details);

        ZoneId zoneId = ZoneId.of("Asia/Ho_Chi_Minh");

        LocalDate documentDateLocal = header.getDocumentDate() != null
                ? header.getDocumentDate().atZone(zoneId).toLocalDate()
                : null;

        LocalDate transDateLocal = header.getTransDate() != null
                ? header.getTransDate().atZone(zoneId).toLocalDate()
                : null;

        String documentDateDay = documentDateLocal != null
                ? String.format("%02d", documentDateLocal.getDayOfMonth()) : "";
        String documentDateMonth = documentDateLocal != null
                ? String.format("%02d", documentDateLocal.getMonthValue()) : "";
        String documentDateYear = documentDateLocal != null
                ? String.valueOf(documentDateLocal.getYear()) : "";

        String transDateDay = transDateLocal != null
                ? String.format("%02d", transDateLocal.getDayOfMonth()) : "";
        String transDateMonth = transDateLocal != null
                ? String.format("%02d", transDateLocal.getMonthValue()) : "";
        String transDateYear = transDateLocal != null
                ? String.valueOf(transDateLocal.getYear()) : "";

        String documentNo = header.getDocumentNo() != null ? header.getDocumentNo() : "";
        String description = header.getDescription() != null ? header.getDescription() : "";

        String companyName = "";
        String createByOrgName = "";
        String accountDebitName = "";
        String accountCreditName = "";

        try {
            Map<String, Object> companyDTO = executeMdService.getCompanyById(cid, uid);
            Map<String, Object> employeeInfo = employeeSharedService.getEmployeeInfo(cid, header.getCreateBy());

            if (companyDTO != null) {
                if (companyDTO.get("companyName") != null) {
                    companyName = companyDTO.get("companyName").toString();
                }
            }

            if (employeeInfo != null && employeeInfo.get("orgName") != null) {
                createByOrgName = employeeInfo.get("orgName").toString();
            }

        } catch (Exception ex) {
            log.debug("Get summary info error: {}", ex.getMessage());
        }

        // Bảng chi tiết
        List<Map<String, Object>> transactions = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        Set<String> warehouseNameSet = new LinkedHashSet<>();

        int count = 0;
        for (ItemTransactionResponseDTO d : details) {
            Map<String, Object> row = new HashMap<>();
            row.put("no", ++count);
            row.put("itemName", d.getItemName() != null ? d.getItemName() : "");
            row.put("itemCode", d.getItemCode() != null ? d.getItemCode() : "");
            row.put("unitCode", d.getUnitName() != null ? d.getUnitName() : "");
            row.put("refQuantity", d.getPoQuantity() != null ? formatQuantity(d.getPoQuantity()) : "");
            row.put("quantity", d.getQuantity() != null ? formatQuantity(d.getQuantity()) : "");
            row.put("unitCost", d.getUnitCost() != null ? formatAmount(d.getUnitCost()) : "");
            row.put("totalAmount", d.getTotalAmount() != null ? formatAmount(d.getTotalAmount()) : "");
            row.put("siteName", d.getSiteName() != null ? d.getSiteName() : "");
            row.put("warehouseName", d.getWarehouseName() != null ? d.getWarehouseName() : "");
            row.put("toWarehouseName", d.getToWarehouseName() != null ? d.getToWarehouseName() : "");
            row.put("locationPathName", d.getLocationPath() != null
                    ? d.getLocationPath() : d.getLocationName() != null
                    ? d.getLocationName() : "");
            row.put("accountDebitName", d.getDebit() != null ? d.getDebit() : "");
            row.put("accountCreditName", d.getCredit() != null ? d.getCredit() : "");

            totalAmount = totalAmount.add(d.getTotalAmount() != null ? d.getTotalAmount() : BigDecimal.ZERO);
            accountDebitName = d.getDebit() != null ? d.getDebit() : "";
            accountCreditName = d.getCredit() != null ? d.getCredit() : "";

            if (d.getWarehouseName() != null && !d.getWarehouseName().isBlank()) {
                warehouseNameSet.add(d.getWarehouseName().trim());
            }

            transactions.add(row);
        }

        String warehouseNames = String.join(", ", warehouseNameSet);

        String totalAmountText = NumberToWordsUtil.toVietnameseWords(totalAmount);

        Map<String, Object> props = new HashMap<>();
        props.put("companyName", companyName);
        props.put("createByOrgName", createByOrgName);

        props.put("documentDateDay", documentDateDay);
        props.put("documentDateMonth", documentDateMonth);
        props.put("documentDateYear", documentDateYear);
        props.put("documentNo", documentNo);

        props.put("description", description);
        props.put("warehouseNames", warehouseNames);

        props.put("accountDebitName", accountDebitName);
        props.put("accountCreditName", accountCreditName);

        // table
        props.put("transactions", transactions);

        props.put("totalAmount", formatAmount(totalAmount));
        props.put("totalAmountText", totalAmountText);

        props.put("transDateDay", transDateDay);
        props.put("transDateMonth", transDateMonth);
        props.put("transDateYear", transDateYear);

        return props;
    }

    private BigDecimal formatQuantity(BigDecimal quantity) {
        return quantity != null
                ? quantity.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
    }

    public static String formatAmount(BigDecimal quantity) {
        BigDecimal value = quantity != null
                ? quantity.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        return new DecimalFormat("#,##0.##").format(value);
    }

}
