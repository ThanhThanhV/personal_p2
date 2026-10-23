package com.xdp.inv.service;

import com.xdp.inv.dto.projection.InvHeaderProjection;
import com.xdp.inv.dto.request.GoodsIssueTransactionSearch;
import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.*;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.cancel_document.process.CancellationExecutionContext;
import com.xdp.inv.handler.import_data.ImportHandlerFactory;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.material.ProductionMaterialImportValidator;
import com.xdp.inv.handler.import_data.product.ProductionProductImportValidator;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.sync_calculation.gi.PickingGICalculationHandler;
import com.xdp.inv.handler.transaction.TransactionProcessor;
import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.handler.transaction.gi.material.GIMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.material.GRMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.product.GRProdTransactionHandler;
import com.xdp.inv.handler.transaction.transfer.TransferPairValidator;
import com.xdp.inv.handler.transaction.transfer.TransferV2InvariantValidator;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.external.ExecuteMdService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.NumberToWordsUtil;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.EmployeeSharedService;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.*;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

    final InvHeaderRepo repo;
    final InvHeaderWriter headerWriter;
    final InvTransactionRepo invTransactionRepo;
    final LotTransactionRepo lotTransactionRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    final TransactionTypeMappingService transactionTypeMappingService;
    // final SiteService siteService;
    // final WorkflowConfigService workflowConfigService;
    final WorkflowService workflowService;
    final SupportService supportService;
    final UnitSharedService unitSharedService;
    final TransactionTypeSharedService transactionTypeSharedService;
    final WmsInboundRequestExecutionService inboundRequestExecutionService;
    final WmsTransferRequestExecutionService transferRequestExecutionService;
    final WmsRequestHeaderRepo wmsRequestHeaderRepo;
    final WmsTaskLineRepo wmsTaskLineRepo;
    final RedisLockService redisLockService;
    final TransactionTemplate transactionTemplate;
    final SerialFacade serialFacade;
    final AccountUsageValidator accountUsageValidator;
    final ProductionMaterialImportValidator productionMaterialImportValidator;
    final ProductionProductImportValidator productionProductImportValidator;
    final PrdInvRefService prdInvRefService;
    final ObjectProvider<GIMaterialTransactionHandler> giMaterialTransactionHandlerProvider;
    final ObjectProvider<GRMaterialTransactionHandler> grMaterialTransactionHandlerProvider;
    final ObjectProvider<GRProdTransactionHandler> grProdTransactionHandlerProvider;
    final AdjustAuditTransactionBusiness adjustAuditTransactionBusiness;
    final GrPoRefService grPoRefs;
    final ExecuteMdService executeMdService;
    final EmployeeSharedService employeeSharedService;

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

    private ItemExchangeService getItemExchangeService() {
        return StaticContextAccessor.getBean(ItemExchangeService.class);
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
            RequestContext context,
            InvHeaderDTO headerDTO,
            String source
    ) {
        return validateApprovalPostingAccounts(context, headerDTO, source, null);
    }

    private Set<String> validateApprovalPostingAccounts(
            RequestContext context,
            InvHeaderDTO headerDTO,
            String source,
            Set<String> preloadedPostableAccountCodes
    ) {
        List<com.xdp.inv.dto.response.AccountResponse> accounts =
                getInvAccountingService().getInvAccountByHeader(context, headerDTO.getId());
        if (accounts.isEmpty()) {
            return preloadedPostableAccountCodes == null
                    ? Set.of()
                    : preloadedPostableAccountCodes;
        }
        Set<String> postableAccountCodes = preloadedPostableAccountCodes == null
                ? accountUsageValidator.loadPostableAccountCodes(context, source)
                : preloadedPostableAccountCodes;
        accountUsageValidator.validateCodes(
                context,
                accounts.stream()
                        .map(com.xdp.inv.dto.response.AccountResponse::getAccounting)
                        .toList(),
                postableAccountCodes,
                source
        );
        return postableAccountCodes;
    }

    private WmsTaskService getWmsTaskService() {
        return StaticContextAccessor.getBean(WmsTaskService.class);
    }

    private WmsConfigService getWmsConfigService() {
        return StaticContextAccessor.getBean(WmsConfigService.class);
    }

    private WmsGiExecutionPolicyService getWmsGiExecutionPolicyService() {
        return StaticContextAccessor.getBean(WmsGiExecutionPolicyService.class);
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
        checkExists(context, dto);

        Map<Long, List<InfoMessageDTO>> auditErrors = AdjustAuditTransactionBusiness.isAudit(dto.getType(), dto.getTransType())
                ? adjustAuditTransactionBusiness.prepare(context, request, null) : Map.of();
        if (!auditErrors.isEmpty()) return new InvResponse().buildInfoResponse(dto, auditErrors);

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

        dto.setId(header.getId());
        // Trả mã / số chứng từ vừa sinh để bên gọi (vd mrp-service) lưu tham chiếu chứng từ kho
        dto.setCode(header.getCode());
        dto.setDocumentNo(header.getDocumentNo());
        dto.setRequestSourceType(header.getRequestSourceType());
        dto.setRefType(header.getRefType());
        if (request.getItem() != null) {
            dto.setTransactions(request.getItem().getTransactions());
        }

        // Chi tiết đã chốt tổng tiền; header chỉ INSERT một lần với dữ liệu cuối.
        headerWriter.insert(context, header);
        dto.setTotalAmount(header.getTotalAmount());
        serialFacade.create(context, dto);

        return new InvResponse().buildInfoResponse(dto, infoMessages);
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

        // Cap nhap Site
        // updateSite(context, entity, dto.getSiteCode(), dto.getToSiteId());

        if (TransactionType.GR_PO.getValue().equals(entity.getTransType())) grPoRefs.preserveOrigin(entity);
        entity.update(context, dto);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context, dto));
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, entity.getTransDate());

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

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
        Map<Long, List<InfoMessageDTO>> auditErrors = AdjustAuditTransactionBusiness.isAudit(dto.getType(), dto.getTransType())
                ? adjustAuditTransactionBusiness.prepare(context, request, entity) : Map.of();
        if (!auditErrors.isEmpty()) return new InvResponse().buildInfoResponse(dto, auditErrors);
        // Validate from processSave
        validateProcessSave(entity);

        // Cap nhap Site
        // updateSite(context, entity, dto.getSiteCode(), dto.getToSiteId());

        if (TransactionType.GR_PO.getValue().equals(entity.getTransType())) grPoRefs.preserveOrigin(entity);
        entity.update(context, dto);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context, dto));
        }

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        String transType = dto.getTransType().toUpperCase(Locale.ROOT);
        Map<Long, List<InfoMessageDTO>> infoMessages = processV2Details(context, entity, transType, request);

        lotTransactionRepo.flush();
        dto.setId(entity.getId());
        dto.setRequestSourceType(entity.getRequestSourceType());
        dto.setRefType(entity.getRefType());
        dto.setTransaction(entity.getTransaction());
        if (request.getItem() != null) {
            dto.setTransactions(request.getItem().getTransactions());
        }
        headerWriter.update(context, entity);
        dto.setTotalAmount(entity.getTotalAmount());
        serialFacade.update(context, dto);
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
    public void updateTotalAmountByLotTrans(RequestContext context, Long headerId, String refType, Set<Long> ignoreIds) {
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
        List<ItemTransactionResponse> items = invTransactionRepo
                .getByInvHeader(context.getCompanyId(), header.getId()).toList();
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

    // Bản đọc nội bộ không khai báo transaction; transaction thuộc về method
    // orchestration đang gọi, ví dụ finishRequestInTransaction.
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
    public List<InvHeaderDTO> findGoodsIssuesWithTransactions(RequestContext context, GoodsIssueTransactionSearch search) {
        if (search.getFromDate().isAfter(search.getToDate())) {
            return List.of();
        }
        Set<Long> itemIds = ObjectUtils.isEmpty(search.getItemIds()) ? Set.of(-1L) : search.getItemIds();
        Set<Integer> statuses = ObjectUtils.isEmpty(search.getStatuses()) ? Set.of(-1) : search.getStatuses();

        Map<Long, List<InvTransactionDTO>> transactionsByHeader;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.findGoodsIssueTransactions(
                context.getCompanyId(), TransactionType.GI.getValue(),
                search.getFromDate(), search.getToDate(), itemIds, statuses)) {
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
        if (CompareUtil.compare(search.getStatusWork(), -1)) {
            return repo.searchAll(
                    context.getCompanyId(), context.getRequester(), search.getKeyword(),
                    search.getTransactions(), search.getTranTypes(), search.getCreators(),
                    search.getFromDocumentDate(), search.getToDocumentDate(),
                    search.getCheckFromDate(), search.getCheckToDate(),
                    search.getStatuses(), hasDetailFilter, siteIds, warehouseIds, itemCodeIds, itemCodes, pageable
            ).map(InvHeaderProjection::toDTO).map(this::enrichWorkflowConfig);
        }
        return repo.searchWithTask(
                context.getCompanyId(), context.getRequester(), search.getKeyword(),
                search.getTransactions(), search.getTranTypes(), search.getCreators(),
                search.getFromDocumentDate(), search.getToDocumentDate(),
                search.getCheckFromDate(), search.getCheckToDate(),
                search.getStatuses(), search.getStatusWork(), hasDetailFilter, siteIds, warehouseIds, itemCodeIds, itemCodes, pageable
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

    /**
     * Chỉ tính snapshot còn lại; API lô ghi header sau khi xóa/sửa và flush chi tiết.
     */
    @Transactional(readOnly = true)
    public void calculateTotalAmountByLotTrans(RequestContext context, InvHeader header, Set<Long> ignoreTransactionIds) {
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

        Map<Long, BigDecimal> requestHoldByLot = itemWarehouseAllocationRepo
                .sumActiveRemainingByLot(
                        context.getCompanyId(),
                        lotIds,
                        ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                        Set.of(
                                ApplicationConstants.AllocationState.HOLD.name(),
                                ApplicationConstants.AllocationState.CONFIRMED.name()
                        )
                )
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (BigDecimal) row[1],
                        BigDecimal::add
                ));

        // 4. Cộng gộp toàn bộ vế nguồn của chính phiếu theo lô. Nếu kiểm tra từng
        // dòng riêng lẻ, hai dòng cùng lấy một lô có thể cùng vượt qua validation.
        Set<Long> sourceItemIds = currentLotTransactions.stream()
                .filter(transaction -> Objects.equals(
                        transaction.getRefType(),
                        ApplicationConstants.TransferType.SOURCE.getValue()
                ))
                .map(LotTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        ItemExchangeService itemExchangeService = getItemExchangeService();
        Map<Long, ItemDTO> itemsById = itemExchangeService
                .getItemMapWithExchanges(context, sourceItemIds);

        Map<Long, BigDecimal> currentQuantityByLot = sumSourceQuantitiesByLot(
                currentLotTransactions,
                transaction -> {
                    ItemDTO item = itemsById.get(transaction.getItemId());
                    if (item == null) {
                        throw new BusinessException(ValidationCode.item_not_found_or_inactive);
                    }

                    return itemExchangeService.convertQuantity(
                            transaction.getItemId(),
                            transaction.getUnit(),
                            item.getUnit(),
                            Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO),
                            item
                    );
                }
        );

        Map<Long, BigDecimal> effectivePendingByLot = new HashMap<>(pendingQtyMap);
        requestHoldByLot.forEach((lotId, quantity) ->
                effectivePendingByLot.merge(lotId, quantity, BigDecimal::add));
        // Chỉ tải phiếu gây thiếu khi có lỗi; không thêm query vào đường gửi duyệt thành công.
        com.xdp.inv.handler.transaction.transfer.TransferAvailabilityDiagnostics.validateSubmission(
                context, invHeader, lotMasterMap, effectivePendingByLot,
                currentQuantityByLot, lotTransactionRepo);
        validateAggregatedLotAvailability(
                lotMasterMap,
                effectivePendingByLot,
                currentQuantityByLot
        );
    }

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

    static Map<Long, BigDecimal> sumSourceQuantitiesByLot(
            List<LotTransaction> transactions
    ) {
        return sumSourceQuantitiesByLot(
                transactions,
                transaction -> Optional.ofNullable(transaction.getQuantity())
                        .orElse(BigDecimal.ZERO)
        );
    }

    static Map<Long, BigDecimal> sumSourceQuantitiesByLot(
            List<LotTransaction> transactions,
            Function<LotTransaction, BigDecimal> quantityResolver
    ) {
        return transactions.stream()
                .filter(transaction -> Objects.equals(
                        transaction.getRefType(),
                        ApplicationConstants.TransferType.SOURCE.getValue()
                ))
                .filter(transaction -> transaction.getLotId() != null)
                .collect(Collectors.toMap(
                        LotTransaction::getLotId,
                        quantityResolver,
                        BigDecimal::add
                ));
    }

    public InvHeader startRequest(RequestContext context, Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        InvHeader snapshot = findByIdInternal(context, id);
        rejectLegacyTransfer(snapshot.getTransaction());
        log.info("---> InvHeaderService.startRequest() ---> Start | companyId={} headerId={} headerCode={} " +
                        "transaction={} refType={} status={}",
                context.getCompanyId(), snapshot.getId(), snapshot.getCode(), snapshot.getTransaction(),
                snapshot.getRefType(), snapshot.getStatus());
        boolean wmsRequestGoodsIssue = isWmsRequestGI(snapshot);
        boolean transfer = isTransfer(snapshot);
        boolean localWmsGoodsIssue = Objects.equals(
                snapshot.getTransaction(),
                TransactionType.GI.getValue()
        )
                && getWmsGiExecutionPolicyService().requiresLocalPicking(context, snapshot);
        boolean productionLinked = isProductionLinked(snapshot);

        if (!wmsRequestGoodsIssue && !localWmsGoodsIssue && !transfer && !productionLinked) {
            return transactionTemplate.execute(status -> startRequestInTransaction(context, id));
        }

        Set<String> lockKeys = new LinkedHashSet<>();

        if (productionLinked) {
            addProductionOrderLockKeys(context, id, lockKeys);
        }

        if (wmsRequestGoodsIssue) {
            findInvTransactions(context, id).stream()
                    .map(InvTransaction::getRefId)
                    .filter(Objects::nonNull)
                    .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                            requestLineId
                    ))
                    .distinct()
                    .forEach(lockKeys::add);
        }

        if (transfer) {
            lockKeys.add(RedisLockService.LockKeyBuilder.invHeader(
                    context.getCompanyId(), id));
            List<LotTransaction> transferTransactions = findTransferTransactions(
                    context,
                    id
            );
            addTransferStockLockKeys(
                    context,
                    transferTransactions,
                    lockKeys
            );

            if (isWmsRequestTransfer(snapshot)) {
                transferTransactions.stream()
                        .filter(transaction -> Objects.equals(
                                transaction.getRefType(),
                                ApplicationConstants.TransferType.SOURCE.getValue()
                        ))
                        .map(LotTransaction::getRefId)
                        .filter(Objects::nonNull)
                        .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                                context.getCompanyId(),
                                ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                                requestLineId
                        ))
                        .forEach(lockKeys::add);
            }
        }

        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                id
        ));

        // Redis lock bao trọn transaction claim để hai GI không lấy cùng phần giữ tồn.
        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(status -> {
                    if (transfer) {
                        validateTransferLockSnapshot(context, id, lockKeys);
                    }

                    return startRequestInTransaction(context, id);
                }),
                2,
                100
        );
    }

    private boolean isTransfer(InvHeader header) {
        return header != null
                && TransactionType.TRANSFER.getValue().equals(header.getTransaction());
    }

    private boolean isWmsRequestTransfer(InvHeader header) {
        return isTransfer(header)
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType());
    }

    private List<LotTransaction> findTransferTransactions(
            RequestContext context,
            Long headerId
    ) {
        return transactionTemplate.execute(transactionStatus -> {
            try (Stream<LotTransaction> stream = lotTransactionRepo
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
                return stream.toList();
            }
        });
    }

    private List<InvTransaction> findInvTransactions(
            RequestContext context,
            Long headerId
    ) {
        return transactionTemplate.execute(transactionStatus -> {
            try (Stream<InvTransaction> stream = invTransactionRepo
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
                return stream.toList();
            }
        });
    }

    private List<WmsTaskLine> findWmsTaskLinesByRefHeaderCode(
            RequestContext context,
            String refHeaderCode
    ) {
        return transactionTemplate.execute(transactionStatus -> {
            try (Stream<WmsTaskLine> stream = wmsTaskLineRepo
                    .streamAllByCompanyIdAndRefHeaderCode(
                            context.getCompanyId(),
                            refHeaderCode
                    )) {
                return stream.toList();
            }
        });
    }

    /**
     * Khóa toàn bộ khóa tồn mà TRANSFER có thể thay đổi. Danh sách được gom trước rồi
     * RedisLockService sắp xếp để nhiều phiếu khóa cùng thứ tự, tránh deadlock.
     */
    private void addTransferStockLockKeys(
            RequestContext context,
            List<LotTransaction> transactions,
            Collection<String> lockKeys
    ) {
        Long companyId = context.getCompanyId();

        transactions.stream()
                .map(LotTransaction::getLotId)
                .filter(Objects::nonNull)
                .filter(lotId -> lotId > 0)
                .map(lotId -> RedisLockService.LockKeyBuilder.lot(companyId, lotId))
                .forEach(lockKeys::add);

        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemSite(
                        companyId,
                        transaction.getItemId(),
                        transaction.getSiteId()
                ))
                .forEach(lockKeys::add);

        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null
                        && transaction.getWarehouseId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        companyId,
                        transaction.getItemId(),
                        transaction.getSiteId(),
                        transaction.getWarehouseId(),
                        transaction.getLocationId()
                ))
                .forEach(lockKeys::add);
    }

    /**
     * Dòng TRANSFER được đọc trước khi lấy Redis lock. Sau khi đã giữ cả khóa header,
     * đọc lại một lần để chắc chắn không có lần sửa vừa hoàn tất làm đổi khóa tồn.
     * Nếu snapshot đổi, dừng an toàn và client gửi lại thao tác với snapshot mới.
     */
    private void validateTransferLockSnapshot(
            RequestContext context,
            Long headerId,
            Collection<String> acquiredLockKeys
    ) {
        Set<String> currentLockKeys = new LinkedHashSet<>();
        addTransferStockLockKeys(
                context,
                findTransferTransactions(context, headerId),
                currentLockKeys
        );

        if (!acquiredLockKeys.containsAll(currentLockKeys)) {
            throw new BusinessException(
                    ValidationCode.wms_lock_validate_invalid_key,
                    headerId
            );
        }
    }

    private InvHeader startRequestInTransaction(RequestContext context, Long id) {
        InvHeader invHeader = findByIdInternal(context, id);
        if (adjustAuditTransactionBusiness != null && AdjustAuditTransactionBusiness.isAudit(invHeader.getType(), invHeader.getTransaction())) {
            adjustAuditTransactionBusiness.lockDocument(context, id);
            invHeader = findByIdInternal(context, id);
            adjustAuditTransactionBusiness.validatePersisted(context, invHeader);
        }
        validate(context, invHeader);

        if (!Objects.equals(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ValidationCode.inv_header_not_init);
        }

        // Freeze the effective WMS profile for the entire document lifecycle.
        Map<String, Object> snapshotSourceData = invHeader.getData() != null
                ? new LinkedHashMap<>(invHeader.getData())
                : new LinkedHashMap<>();
        // Snapshot fields are server-owned; never trust values supplied in create/update payloads.
        snapshotSourceData.remove(WmsConfigService.SNAPSHOT_KEY);
        snapshotSourceData.remove(WmsConfigService.SNAPSHOT_VERSION_KEY);
        WmsRequestHeader sourceRequest = invHeader.isWmsRequestSource()
                && !StringUtils.isBlank(invHeader.getRefCode())
                ? wmsRequestHeaderRepo.findByCompanyIdAndCode(
                context.getCompanyId(),
                invHeader.getRefCode()
        ).orElse(null)
                : null;
        InvHeader sourceDocument = ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equals(invHeader.getRefType())
                && !StringUtils.isBlank(invHeader.getRefCode())
                ? repo.findByCompanyIdAndCode(
                context.getCompanyId(),
                invHeader.getRefCode()
        ).orElse(null)
                : null;
        if (sourceDocument != null
                && sourceDocument.getData() != null
                && sourceDocument.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)) {
            snapshotSourceData.put(
                    WmsConfigService.SNAPSHOT_KEY,
                    sourceDocument.getData().get(WmsConfigService.SNAPSHOT_KEY)
            );
            snapshotSourceData.put(
                    WmsConfigService.SNAPSHOT_VERSION_KEY,
                    sourceDocument.getData().get(WmsConfigService.SNAPSHOT_VERSION_KEY)
            );
            invHeader.setData(snapshotSourceData);
        } else if (sourceRequest != null
                && sourceRequest.getWmsConfigData() != null
                && sourceRequest.getWmsConfigData().containsKey(WmsConfigService.SNAPSHOT_KEY)) {
            Object inheritedSnapshot = sourceRequest.getWmsConfigData()
                    .get(WmsConfigService.SNAPSHOT_KEY);
            snapshotSourceData.put(WmsConfigService.SNAPSHOT_KEY, inheritedSnapshot);
            snapshotSourceData.put(
                    WmsConfigService.SNAPSHOT_VERSION_KEY,
                    sourceRequest.getWmsConfigVersion()
            );
            invHeader.setData(snapshotSourceData);
        } else if (!isWmsManagedDocument(invHeader, snapshotSourceData)) {
            // Chứng từ trực tiếp không có nguồn WMS không được tự ghi snapshot cấu hình.
            // Nếu ghi snapshot ở đây, các bước approve sau đó có thể hiểu nhầm là luồng
            // giữ/nhả của WMS và bỏ qua calculation Inventory Core.
            invHeader.setData(snapshotSourceData);
        } else {
            invHeader.setData(getWmsConfigService().snapshot(
                    context,
                    snapshotSourceData,
                    invHeader.getDocumentDate()
            ));
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, invHeader.getTransDate());

        if (isWmsRequestGI(invHeader)) {
            List<InvTransaction> transactions = findInvTransactions(context, invHeader.getId());
            getItemWarehouseAllocationService().normalizeRequestGiStorageEntities(
                    context,
                    transactions
            );
            invTransactionRepo.saveAll(transactions);
        }

        // Validate giao dich
        validateTransaction(context, invHeader);
        validateInboundRequestReference(context, invHeader);

        // Kiem tra du lieu Huy chung tu
        checkCancelDocument(context, invHeader);

        // GI-MATERIAL là nhánh sản xuất riêng: khóa và đối soát lại BOM ngay
        // trước khi chuyển phiếu sang PENDING, tránh phiếu nháp cũ vượt số còn lại.
        if (isGiMaterial(invHeader)) {
            giMaterialTransactionHandlerProvider.getObject().validatePersisted(context, invHeader);
        }
        if (isGrMaterial(invHeader)) {
            grMaterialTransactionHandlerProvider.getObject().validatePersisted(context, invHeader);
        }
        if (isGrProd(invHeader)) {
            grProdTransactionHandlerProvider.getObject().validatePersisted(context, invHeader);
        }

        // Doc cau hinh Item moi nhat, can chinh serial draft va dong bang snapshot
        // truoc khi workflow chuyen phieu sang PENDING.
        serialFacade.prepareForSubmission(context, invHeader);

        // Xu ly Giu so luong Ton kho, Cap nhap gia cho Giao dich GI
        if (Objects.equals(invHeader.getTransaction(), TransactionType.GI.getValue())) {
            if (ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode().equals(invHeader.getRequestSourceType())) {
                getItemWarehouseAllocationService().claimRequestGI(
                        context,
                        invHeader,
                        getWmsGiExecutionPolicyService().requiresLocalPicking(context, invHeader)
                );
            } else {
                getItemWarehouseAllocationService().processGI(context, invHeader);
            }
        }

        // TRANSFER V2: claim request WMS (nếu có) và kiểm tra lại tồn dưới multi-lock bên ngoài.
        if (Objects.equals(invHeader.getTransaction(), TransactionType.TRANSFER.getValue())) {
            transferRequestExecutionService.claim(context, invHeader);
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
        // Ghi usage truoc workflow; neu transaction kho loi thi go usage qua API PO.
        if (TransactionType.GR_PO.getValue().equals(invHeader.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(invHeader.getRefType())) {
            grPoRefs.submit(context, invHeader);
        }
        workflowService.startRequest(context, invHeader.getId(), entity, rootType, invHeader.getCode(), variables);
        invHeader.setStatus(ApplicationConstants.STATUS_PENDING);
        invHeader.setModifiedDate(Instant.now());
        synchronizeGrPoTransactionStatus(context, invHeader);
        InvHeader savedHeader = headerWriter.update(context, invHeader);
        log.info("---> InvHeaderService.startRequest() ---> Saved pending | companyId={} headerId={} " +
                        "headerCode={} status={}",
                context.getCompanyId(), savedHeader.getId(), savedHeader.getCode(), savedHeader.getStatus());
        return savedHeader;
    }

    private boolean isWmsManagedDocument(
            InvHeader header,
            Map<String, Object> data
    ) {
        if (header == null) {
            return false;
        }
        if (header.isWmsRequestSource()) {
            return true;
        }
        Object mode = data != null
                ? data.get(WmsGiExecutionPolicyService.EXECUTION_MODE_KEY)
                : null;
        return mode != null
                && WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS.name()
                .equalsIgnoreCase(mode.toString().trim());
    }

    private boolean isWmsRequestGI(InvHeader header) {
        return Objects.equals(header.getTransaction(), TransactionType.GI.getValue())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType());
    }

    private void validateInboundRequestReference(RequestContext context, InvHeader invHeader) {
        if (!Objects.equals(invHeader.getTransaction(), TransactionType.GR.getValue())) {
            return;
        }
        InvHeaderDTO headerDTO = getByIdInternal(context, invHeader.getId());
        List<InvTransactionDTO> transactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(
                context.getCompanyId(), invHeader.getId(), true)) {
            transactions = stream.toList();
        }
        inboundRequestExecutionService.validateReference(context, headerDTO, transactions);
    }

    public InvHeader cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        InvHeader snapshot = findByIdInternal(context, rootId);

        boolean localWmsGoodsIssue = Objects.equals(
                snapshot.getTransaction(),
                TransactionType.GI.getValue()
        )
                && getWmsGiExecutionPolicyService().requiresLocalPicking(context, snapshot);
        boolean transfer = isTransfer(snapshot);

        if (!localWmsGoodsIssue && !transfer) {
            return transactionTemplate.execute(transactionStatus ->
                    cancelRequestInTransaction(context, status, request));
        }

        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                rootId
        ));

        List<InvTransaction> transactions = findInvTransactions(context, rootId);

        if (transfer) {
            lockKeys.add(RedisLockService.LockKeyBuilder.invHeader(
                    context.getCompanyId(), rootId));
            List<LotTransaction> transferTransactions = findTransferTransactions(
                    context,
                    rootId
            );
            addTransferStockLockKeys(context, transferTransactions, lockKeys);

            if (isWmsRequestTransfer(snapshot)) {
                transferTransactions.stream()
                        .filter(transaction -> Objects.equals(
                                transaction.getRefType(),
                                ApplicationConstants.TransferType.SOURCE.getValue()
                        ))
                        .map(LotTransaction::getRefId)
                        .filter(Objects::nonNull)
                        .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                                context.getCompanyId(),
                                ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                                requestLineId
                        ))
                        .forEach(lockKeys::add);
            }
            if (snapshot.isReleasedTransfer()) {
                lockKeys.addAll(getWmsTaskService()
                        .buildTransferCancellationLockKeys(
                                context,
                                snapshot.getCode()
                        ));
            }
        }

        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null
                        && transaction.getWarehouseId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        transaction.getItemId(),
                        transaction.getSiteId(),
                        transaction.getWarehouseId(),
                        transaction.getLocationId()
                ))
                .forEach(lockKeys::add);

        // Chỉ GI tham chiếu REQ-GI mới lấy khóa nguồn REQ-GI.
        // TRANSFER từ WMS đã có nhánh khóa REQ-TRANSFER riêng phía trên.
        if (isWmsRequestGI(snapshot)) {
            transactions.stream()
                    .map(InvTransaction::getRefId)
                    .filter(Objects::nonNull)
                    .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                            requestLineId
                    ))
                    .forEach(lockKeys::add);
        }

        if (localWmsGoodsIssue) {
            List<WmsTaskLine> taskLines = findWmsTaskLinesByRefHeaderCode(
                    context,
                    snapshot.getCode()
            );

            taskLines.stream()
                    .map(WmsTaskLine::getTaskId)
                    .filter(Objects::nonNull)
                    .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                            context.getCompanyId(),
                            taskId
                    ))
                    .forEach(lockKeys::add);

            taskLines.stream()
                    .filter(line -> line.getSiteId() != null
                            && line.getWarehouseId() != null
                            && line.getItemId() != null)
                    .flatMap(line -> Stream.of(
                                    line.getFromLocationId(),
                                    line.getToLocationId()
                            ).filter(Objects::nonNull)
                            .map(locationId -> RedisLockService.LockKeyBuilder.itemLocation(
                                    context.getCompanyId(),
                                    line.getSiteId(),
                                    line.getWarehouseId(),
                                    locationId,
                                    line.getItemId(),
                                    line.getLotId()
                            )))
                    .forEach(lockKeys::add);
        }

        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(transactionStatus ->
                        cancelRequestInTransaction(context, status, request)),
                2,
                100
        );
    }

    private InvHeader cancelRequestInTransaction(
            RequestContext context,
            Integer status,
            WorkflowRequest request
    ) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);

        // Validate trang thai
        ValidateUtils.validateStatusCancel(processStatus);

        InvHeader entity = findByIdInternal(context, rootId);

        if (adjustAuditTransactionBusiness != null && AdjustAuditTransactionBusiness.isAudit(entity.getType(), entity.getTransaction())) {
            adjustAuditTransactionBusiness.lockDocument(context, rootId);
            entity = findByIdInternal(context, rootId);
            adjustAuditTransactionBusiness.lockReference(context, entity);
        }

        // Trang thai truoc do
        Integer prevStatus = entity.getStatus();
        if (TransactionType.GR_PO.getValue().equals(entity.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(entity.getRefType())
                && Objects.equals(prevStatus, ApplicationConstants.STATUS_PENDING)) {
            grPoRefs.release(context, entity);
        }

        // ADJ chưa hỗ trợ đảo tồn sau ghi sổ. Không chỉ đổi trạng thái phiếu đã duyệt
        // sang hủy trong khi lot/kho/site và lịch sử vẫn giữ biến động đã phê duyệt.
        if (Set.of(TransactionType.ADJ_IN.getValue(), TransactionType.ADJ_OUT.getValue())
                .contains(entity.getTransaction())
                && !Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(prevStatus)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }

        List<InvTransaction> invTransactions = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), entity.getId())
                .toList();

        if (isWmsRequestTransfer(entity)) {
            if (entity.isPostedTransfer()) {
                throw new BusinessException(
                        ValidationCode.inv_header_not_pending
                );
            }
            if (entity.isReleasedTransfer()) {
                getWmsTaskService().cancelTransferForTrn(
                        context,
                        entity.getId(),
                        entity.getCode()
                );
                transferRequestExecutionService.cancelClaim(
                        context,
                        entity.getId()
                );
                entity.markWmsTransferExecutionState(
                        InvHeader.WMS_TRANSFER_CANCELLED
                );
            } else if (Set.of(
                    ApplicationConstants.STATUS_NEW,
                    ApplicationConstants.STATUS_PENDING
            ).contains(prevStatus)) {
                transferRequestExecutionService.cancelClaim(
                        context,
                        entity.getId()
                );
            }
        }

        if (shouldProcessBusinessCancel(entity, prevStatus, invTransactions)) {
            rollbackGoodsIssueReservation(context, entity);
        }
        if (Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(prevStatus)) {
            cancelSerialDraft(context, entity);
        }

        if (Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            entity.setStatus(processStatus);
            synchronizeGrPoTransactionStatus(context, entity);
            headerWriter.update(context, entity);
            return entity;
        }

        String entityName = StringUtils.toEntityName(InvHeader.class);
        String rootType = ApplicationConstants.WorkflowRootType.resolveFromTransType(
                entity.getTransType(), entity.getTransaction());
        workflowService.cancelRequest(context, entity.getId(), entityName, rootType);
        entity.setStatus(processStatus);
        synchronizeGrPoTransactionStatus(context, entity);
        headerWriter.update(context, entity);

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

    /**
     * Hoàn trả phần giữ tồn của GI chưa ghi sổ. Dùng chung cho người dùng hủy
     * và workflow callback từ chối để hai đường kết thúc có cùng hậu quả nghiệp vụ.
     */
    private void rollbackGoodsIssueReservation(
            RequestContext context,
            InvHeader entity
    ) {
        if (!Objects.equals(entity.getTransaction(), TransactionType.GI.getValue())) {
            return;
        }

        // GI trực tiếp sở hữu Picking của chính nó. GI từ REQ-GI chỉ trả claim;
        // Picking nguồn vẫn có thể được dùng cho GI khác của cùng request.
        if (!isWmsRequestGI(entity)
                && getWmsGiExecutionPolicyService().requiresLocalPicking(context, entity)) {
            getWmsTaskService().cancelPickingForGi(
                    context,
                    entity.getId(),
                    entity.getCode()
            );
        }

        if (isWmsRequestGI(entity)) {
            getItemWarehouseAllocationService().cancelRequestGI(
                    context,
                    entity.getId()
            );
        } else {
            getItemWarehouseAllocationService().cancelAllocation(
                    context,
                    entity.getId()
            );
        }
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        if (context == null || context.getCompanyId() == null || StringUtils.isBlank(context.getRequester())
                || request == null || status == null || request.getRootId() == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        // RequestContext.of(...) chỉ tạo tham số; @PreUpdate của JPA lại đọc context trên thread.
        // Giữ context đúng qua cả lấy khóa/retry và commit để callback không ghi audit null hoặc nhầm người.
        RequestContext threadContext = RequestContext.current();
        Long previousCompanyId = threadContext.getCompanyId();
        String previousRequester = threadContext.getRequester();
        Instant previousRequestTime = threadContext.getRequestTime();
        threadContext.setCompanyId(context.getCompanyId());
        threadContext.setRequester(context.getRequester());
        threadContext.setRequestTime(context.getRequestTime() != null
                ? context.getRequestTime() : Instant.now());
        try {
            finishRequestWithAuditContext(context, status, request);
        } finally {
            // Trả lại context của bên gọi, tránh để lần xử lý sau dùng nhầm company/người dùng.
            threadContext.setCompanyId(previousCompanyId);
            threadContext.setRequester(previousRequester);
            threadContext.setRequestTime(previousRequestTime);
        }
    }

    private void finishRequestWithAuditContext(RequestContext context, Integer status, WorkflowRequest request) {
        Long id = Optional.ofNullable(request.getRootId()).orElse(0L);
        if (CompareUtil.compare(id, 0L)) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        InvHeader snapshot = findByIdInternal(context, id);
        rejectLegacyTransfer(snapshot.getTransaction());
        boolean goodsReceipt = Objects.equals(
                snapshot.getTransaction(),
                TransactionType.GR.getValue()
        );
        boolean transfer = isTransfer(snapshot);
        boolean localWmsGoodsIssue = Objects.equals(
                snapshot.getTransaction(),
                TransactionType.GI.getValue()
        ) && getWmsGiExecutionPolicyService().requiresLocalPicking(context, snapshot);
        boolean productionLinked = isProductionLinked(snapshot);

        boolean auditAdjustment = AdjustAuditTransactionBusiness.isAudit(
                snapshot.getType(), snapshot.getTransaction());
        if (auditAdjustment) AdjustAuditTransactionBusiness.validateCompletionStatus(status);
        if (!goodsReceipt && !localWmsGoodsIssue && !transfer && !productionLinked && !auditAdjustment) {
            transactionTemplate.execute(transactionStatus -> {
                finishRequestInTransaction(context, status, id);
                return null;
            });
            return;
        }

        List<InvTransaction> transactions = findInvTransactions(context, id);

        Set<String> lockKeySet = new LinkedHashSet<>();
        if (productionLinked) {
            transactions.stream()
                    .map(InvTransaction::getPrdOrdId)
                    .filter(Objects::nonNull)
                    .map(orderId -> RedisLockService.LockKeyBuilder.productionOrder(
                            context.getCompanyId(), orderId))
                    .forEach(lockKeySet::add);
        }
        if (isWmsRequestGR(snapshot)) {
            transactions.stream()
                    .map(InvTransaction::getRefHeaderCode)
                    .filter(refCode -> !StringUtils.isBlank(refCode))
                    .map(requestCode -> RedisLockService.LockKeyBuilder.wmsSourceHeader(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                            requestCode
                    ))
                    .forEach(lockKeySet::add);

            transactions.stream()
                    .map(InvTransaction::getRefId)
                    .filter(Objects::nonNull)
                    .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                            requestLineId
                    ))
                    .forEach(lockKeySet::add);
        }

        // Khóa các nguồn WMS và các khóa tồn bị tác động trước khi duyệt GR/GI.
        if (localWmsGoodsIssue && snapshot.isWmsRequestSource()) {
            transactions.stream()
                    .map(InvTransaction::getRefId)
                    .filter(Objects::nonNull)
                    .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                            requestLineId
                    ))
                    .forEach(lockKeySet::add);
        }

        // ItemSite là tồn/giá theo nhà máy nên các kho khác nhau vẫn phải dùng
        // chung khóa này khi cùng cập nhật một hàng hóa trong cùng nhà máy.
        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemSite(
                        context.getCompanyId(),
                        transaction.getItemId(),
                        transaction.getSiteId()
                ))
                .forEach(lockKeySet::add);

        // Khóa tồn chính thức của GR/GI để tránh lost-update trên cùng một khóa tồn.
        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null
                        && transaction.getWarehouseId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        transaction.getItemId(),
                        transaction.getSiteId(),
                        transaction.getWarehouseId(),
                        transaction.getLocationId()
                ))
                .forEach(lockKeySet::add);

        if (goodsReceipt) {
            // Hai GR MANUAL cùng catalog/dimension phải tuần tự hóa cả bước tạo binding
            // và cộng dồn vào LotMaster dùng chung.
            transactions.stream()
                    .filter(transaction -> Boolean.TRUE.equals(transaction.getUseManualLot()))
                    .filter(transaction -> transaction.getSelectedLotCatalogId() != null)
                    .forEach(transaction -> {
                        lockKeySet.add(RedisLockService.LockKeyBuilder.lotCatalog(
                                context.getCompanyId(), transaction.getSelectedLotCatalogId()));
                        if (transaction.getItemId() != null && transaction.getSiteId() != null
                                && transaction.getWarehouseId() != null) {
                            lockKeySet.add(RedisLockService.LockKeyBuilder.lotBinding(
                                    context.getCompanyId(), transaction.getSelectedLotCatalogId(),
                                    transaction.getItemId(), transaction.getSiteId(), transaction.getWarehouseId(),
                                    transaction.getLocationId()));
                        }
                    });

            // GR có vị trí còn cập nhật tồn vật lý item_location.
            transactions.stream()
                    .filter(transaction -> transaction.getItemId() != null
                            && transaction.getWarehouseId() != null
                            && transaction.getLocationId() != null)
                    .map(transaction -> RedisLockService.LockKeyBuilder.itemLocation(
                            context.getCompanyId(),
                            transaction.getSiteId() != null ? transaction.getSiteId() : 0L,
                            transaction.getWarehouseId(),
                            transaction.getLocationId(),
                            transaction.getItemId(),
                            transaction.getLotId()
                    ))
                    .forEach(lockKeySet::add);
        }

        if (localWmsGoodsIssue) {
            List<WmsTaskLine> pickingLines = findWmsTaskLinesByRefHeaderCode(
                    context,
                    snapshot.getCode()
            );

            pickingLines.stream()
                    .map(WmsTaskLine::getTaskId)
                    .filter(Objects::nonNull)
                    .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                            context.getCompanyId(),
                            taskId
                    ))
                    .forEach(lockKeySet::add);

            pickingLines.stream()
                    .filter(line -> line.getSiteId() != null
                            && line.getWarehouseId() != null
                            && line.getItemId() != null)
                    .flatMap(line -> Stream.of(
                                    line.getFromLocationId(),
                                    line.getToLocationId()
                            ).filter(Objects::nonNull)
                            .map(locationId -> RedisLockService.LockKeyBuilder.itemLocation(
                                    context.getCompanyId(),
                                    line.getSiteId(),
                                    line.getWarehouseId(),
                                    locationId,
                                    line.getItemId(),
                                    line.getLotId()
                            )))
                    .forEach(lockKeySet::add);
        }

        if (goodsReceipt
                && ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(snapshot.getRefType())
                && !StringUtils.isBlank(snapshot.getRefCode())) {
            findWmsTaskLinesByRefHeaderCode(context, snapshot.getRefCode())
                    .stream()
                    .map(WmsTaskLine::getTaskId)
                    .filter(Objects::nonNull)
                    .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                            context.getCompanyId(), taskId))
                    .forEach(lockKeySet::add);
        }

        if (transfer) {
            lockKeySet.add(RedisLockService.LockKeyBuilder.invHeader(
                    context.getCompanyId(), id));
            List<LotTransaction> transferTransactions = findTransferTransactions(
                    context,
                    id
            );
            addTransferStockLockKeys(
                    context,
                    transferTransactions,
                    lockKeySet
            );

            if (isWmsRequestTransfer(snapshot)) {
                transferTransactions.stream()
                        .filter(transaction -> Objects.equals(
                                transaction.getRefType(),
                                ApplicationConstants.TransferType.SOURCE.getValue()
                        ))
                        .map(LotTransaction::getRefId)
                        .filter(Objects::nonNull)
                        .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                                context.getCompanyId(),
                                ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                                requestLineId
                        ))
                        .forEach(lockKeySet::add);
            }
        }

        lockKeySet.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));

        // REQ-GR khóa theo dòng nguồn; mọi GR khóa thêm tồn theo vị trí.
        redisLockService.executeMultiLock(
                new ArrayList<>(lockKeySet),
                () -> transactionTemplate.execute(transactionStatus -> {
                    if (transfer) {
                        validateTransferLockSnapshot(context, id, lockKeySet);
                    }
                    if (auditAdjustment) {
                        // Dau phieu co the vua duoc sua truoc khi khoa ton duoc lay.
                        // Khoa header roi doi chieu lai bucket, khong duyet tren tap khoa cu.
                        adjustAuditTransactionBusiness.lockDocument(context, id);
                        validateAuditStockLockSnapshot(context, id, lockKeySet);
                    }

                    finishRequestInTransaction(context, status, id);
                    return null;
                }),
                2,
                100
        );
    }

    /**
     * Sau khi khoa header, chan bucket moi chua nam trong tap khoa ton da lay.
     */
    private void validateAuditStockLockSnapshot(RequestContext context, Long id, Set<String> acquiredKeys) {
        List<InvTransaction> currentRows = findInvTransactions(context, id);
        for (InvTransaction row : currentRows) {
            if (Objects.equals(row.getStatus(), ApplicationConstants.STATUS_INACTIVE)) continue;
            String siteKey = RedisLockService.LockKeyBuilder.itemSite(
                    context.getCompanyId(), row.getItemId(), row.getSiteId());
            String warehouseKey = RedisLockService.LockKeyBuilder.itemWarehouse(
                    context.getCompanyId(), row.getItemId(), row.getSiteId(), row.getWarehouseId(), row.getLocationId());
            if (!acquiredKeys.contains(siteKey) || !acquiredKeys.contains(warehouseKey)) {
                throw new BusinessException(ValidationCode.inv_audit_validate_snapshot, row.getRefHeaderCode(), row.getId());
            }
        }
    }

    private void finishRequestInTransaction(RequestContext context, Integer status, Long id) {
        InvHeaderDTO headerDTO = getByIdInternal(context, id);
        if (Objects.equals(status, ApplicationConstants.STATUS_APPROVED)
                && TransactionType.GR_PO.getValue().equals(headerDTO.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(headerDTO.getRefType())) {
            grPoRefs.reportApprovalResult(context, findByIdInternal(context, id));
        }
        if (adjustAuditTransactionBusiness != null && AdjustAuditTransactionBusiness.isAudit(headerDTO.getType(), headerDTO.getTransaction())) {
            AdjustAuditTransactionBusiness.validateCompletionStatus(status);
            adjustAuditTransactionBusiness.lockDocument(context, id);
            InvHeader auditHeader = findByIdInternal(context, id);
            if (ApplicationConstants.STATUS_APPROVED.equals(status))
                adjustAuditTransactionBusiness.validatePersisted(context, auditHeader);
            else adjustAuditTransactionBusiness.lockReference(context, auditHeader);
            headerDTO = getByIdInternal(context, id);
        }

        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && isGiMaterial(headerDTO)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            // Tái kiểm tra lần cuối khi duyệt. excludeHeaderId trong MRP loại
            // chính phiếu này khỏi commitment để chỉ so với các phiếu khác.
            giMaterialTransactionHandlerProvider.getObject().validatePersisted(context, findByIdInternal(context, id));
        }
        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && isGrMaterial(headerDTO)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            grMaterialTransactionHandlerProvider.getObject().validatePersisted(context, findByIdInternal(context, id));
        }
        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && isGrProd(headerDTO)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            grProdTransactionHandlerProvider.getObject().validatePersisted(
                    context, findByIdInternal(context, id));
        }

        if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
            InvHeader transfer = findByIdInternal(context, id);
            if (requiresTransferTask(context, transfer)) {
                releaseTransferForExecution(context, transfer);
                return;
            }
        }

        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && TransactionType.GI.getValue().equals(headerDTO.getTransaction())
                && getWmsGiExecutionPolicyService().requiresLocalPicking(context, headerDTO)
                && !ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(headerDTO.getRequestSourceType())) {
            releaseGoodsIssueForPicking(context, id);
            return;
        }

        // Trang thai cu
        Integer prevStatus = headerDTO.getStatus();

        if (!CompareUtil.compare(headerDTO.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        headerDTO.setStatus(status);
        headerDTO.setModifiedDate(Instant.now());

        // Xu ly Phe duyet du lieu
        if (Objects.equals(status, ApplicationConstants.STATUS_APPROVED)) {
            boolean postedRequestGi = TransactionType.GI.getValue()
                    .equals(headerDTO.getTransaction())
                    && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                    .equals(headerDTO.getRequestSourceType())
                    && getWmsGiExecutionPolicyService().requiresLocalPicking(
                    context,
                    headerDTO
            );
            if (postedRequestGi) {
                markExecutionState(headerDTO, InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
            }
            processSync(context, headerDTO, prevStatus);
            return;
        }

        InvHeader rejected = findByIdInternal(context, id);
        List<InvTransaction> transactions = findInvTransactions(context, id);
        if (shouldProcessBusinessCancel(rejected, prevStatus, transactions)) {
            rollbackGoodsIssueReservation(context, rejected);
        }
        cancelSerialDraft(context, rejected);
        if (TransactionType.GR_PO.getValue().equals(rejected.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(rejected.getRefType())
                && Objects.equals(prevStatus, ApplicationConstants.STATUS_PENDING)) {
            grPoRefs.release(context, rejected);
        }
        rejected.setStatus(status);
        rejected.setUpdateBy(context.getRequester());
        rejected.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
        synchronizeGrPoTransactionStatus(context, rejected);
        headerWriter.update(context, rejected);
    }

    private void synchronizeGrPoTransactionStatus(RequestContext context, InvHeader header) {
        if (TransactionType.GR.getValue().equals(header.getTransaction())
                && TransactionType.GR_PO.getValue().equals(header.getTransType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())) {
            // Cùng transaction với workflow: lỗi cập nhật dòng phải rollback đầu phiếu.
            invTransactionRepo.synchronizeGrPoStatus(context.getCompanyId(), header.getId(),
                    header.getStatus(), header.getModifiedDate() != null ? header.getModifiedDate() : Instant.now(),
                    context.getRequester());
        }
    }

    private boolean requiresTransferTask(
            RequestContext context,
            InvHeader header
    ) {
        if (!isWmsRequestTransfer(header)) {
            return false;
        }
        TenantWmsConfig config = getWmsConfigService().getWmsConfig(
                context,
                header.getData(),
                header.getDocumentDate()
        );
        return config != null && config.isEnableWarehouseLogistics();
    }

    private void releaseTransferForExecution(
            RequestContext context,
            InvHeader header
    ) {
        if (header.isReleasedTransfer() || header.isPostedTransfer()) {
            return;
        }
        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }

        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        header.setUpdateBy(context.getRequester());
        header.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
        InvHeader released = headerWriter.update(context, header);

        TenantWmsConfig config = getWmsConfigService().getWmsConfig(
                context,
                released.getData(),
                released.getDocumentDate()
        );
        boolean autoCreate = config != null
                && ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode()
                .equals(config.getTransferCreationMode());
        if (!autoCreate) {
            return;
        }

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            createTransferTaskAfterRelease(
                                    context,
                                    released.getId()
                            );
                        }
                    }
            );
        } else {
            createTransferTaskAfterRelease(context, released.getId());
        }
    }

    private void createTransferTaskAfterRelease(
            RequestContext context,
            Long headerId
    ) {
        InvHeader released = findByIdInternal(context, headerId);
        try {
            getWmsTaskService().generateTransferTask(
                    context,
                    released.getCode()
            );
            clearExecutionError(context, released, "wmsTransferCreationError");
        } catch (RuntimeException exception) {
            recordExecutionError(
                    context,
                    released,
                    "wmsTransferCreationError",
                    exception
            );
            log.error(
                    "Cannot auto-create Transfer task for released TRANSFER {}",
                    released.getCode(),
                    exception
            );
        }
    }

    public boolean postReleasedTransferIfReady(
            RequestContext context,
            Long id
    ) {
        InvHeader snapshot = findByIdInternal(context, id);
        if (snapshot.isPostedTransfer()) {
            return true;
        }
        if (!snapshot.isReleasedTransfer()
                || !getWmsTaskService().isTransferCompletedForTrn(
                context,
                snapshot.getCode()
        )) {
            return false;
        }

        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                id
        ));
        List<LotTransaction> transactions = findTransferTransactions(
                context,
                id
        );
        addTransferStockLockKeys(context, transactions, lockKeys);
        transactions.stream()
                .filter(transaction -> ApplicationConstants.TransferType.SOURCE
                        .getValue().equals(transaction.getRefType()))
                .map(LotTransaction::getRefId)
                .filter(Objects::nonNull)
                .map(requestLineId ->
                        RedisLockService.LockKeyBuilder.wmsSourceLine(
                                context.getCompanyId(),
                                ApplicationConstants.WmsRequestType.REQ_TRANSFER
                                        .getCode(),
                                requestLineId
                        ))
                .forEach(lockKeys::add);

        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(transactionStatus ->
                        postReleasedTransferLocked(context, id)),
                2,
                100
        );
    }

    private boolean postReleasedTransferLocked(
            RequestContext context,
            Long id
    ) {
        InvHeader header = findByIdInternal(context, id);
        if (header.isPostedTransfer()) {
            return true;
        }
        if (!header.isReleasedTransfer()
                || !getWmsTaskService().isTransferCompletedForTrn(
                context,
                header.getCode()
        )) {
            return false;
        }

        InvHeaderDTO headerDTO = getByIdInternal(context, id);
        if (isGiMaterial(header)) {
            giMaterialTransactionHandlerProvider.getObject().validatePersisted(context, header);
        }
        headerDTO.setStatus(ApplicationConstants.STATUS_APPROVED);
        markExecutionState(headerDTO, InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY, InvHeader.WMS_TRANSFER_POSTED);
        processSync(
                context,
                headerDTO,
                ApplicationConstants.STATUS_PENDING
        );

        return true;
    }

    private void clearExecutionError(RequestContext context, InvHeader header, String key) {
        if (header.getData() == null || !header.getData().containsKey(key)) {
            return;
        }
        writeExecutionError(context, header.getId(), key, null);
    }

    private void recordExecutionError(
            RequestContext context,
            InvHeader header,
            String key,
            RuntimeException exception
    ) {
        writeExecutionError(context, header.getId(), key, exception.getMessage());
    }

    /**
     * Callback tạo task chạy sau commit: metadata lỗi là một command/transaction mới.
     */
    private void writeExecutionError(RequestContext context, Long id, String key, String error) {
        TransactionTemplate metadataTransaction = new TransactionTemplate(transactionTemplate.getTransactionManager());
        metadataTransaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        metadataTransaction.execute(status -> {
            InvHeader current = findByIdInternal(context, id);
            Map<String, Object> data = current.getData() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(current.getData());
            if (error == null) data.remove(key);
            else data.put(key, error);
            current.setData(data);
            headerWriter.update(context, current);
            return null;
        });
    }

    /**
     * Workflow approval của GI WMS chỉ release chứng từ cho kho. Ghi sổ xuất kho
     * được thực hiện sau, khi execution ledger xác nhận riêng GI đã được lấy đủ.
     */
    private void releaseGoodsIssueForPicking(RequestContext context, Long id) {
        InvHeader header = findByIdInternal(context, id);
        if (header.isReleasedGoodsIssue() || header.isPostedGoodsIssue()) {
            return;
        }
        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }

        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        header.setUpdateBy(context.getRequester());
        header.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime() : Instant.now());
        headerWriter.update(context, header);

    }

    /**
     * Ghi sổ một GI đã release khi toàn bộ transaction của chính GI đã được lấy đủ.
     * Phương thức idempotent để execution cuối, retry API hoặc job có thể gọi lại an toàn.
     */
    public boolean postReleasedGoodsIssueIfReady(RequestContext context, Long id) {
        InvHeader snapshot = findByIdInternal(context, id);
        if (snapshot.isPostedGoodsIssue()) {
            return true;
        }
        if (!snapshot.isReleasedGoodsIssue()) {
            return false;
        }

        List<InvTransaction> transactions = findInvTransactions(context, id);

        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));
        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null
                        && transaction.getWarehouseId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        transaction.getItemId(),
                        transaction.getSiteId(),
                        transaction.getWarehouseId(),
                        transaction.getLocationId()
                ))
                .forEach(lockKeys::add);
        if (snapshot.isWmsRequestSource()) {
            transactions.stream()
                    .map(InvTransaction::getRefId)
                    .filter(Objects::nonNull)
                    .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                            requestLineId
                    ))
                    .forEach(lockKeys::add);
        }

        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(transactionStatus ->
                        postReleasedGoodsIssueLocked(context, id)),
                2,
                100
        );
    }

    private boolean postReleasedGoodsIssueLocked(RequestContext context, Long id) {
        InvHeader header = findByIdInternal(context, id);
        if (header.isPostedGoodsIssue()) {
            return true;
        }
        if (!header.isReleasedGoodsIssue()
                || !getWmsTaskService().isPickingCompletedForGi(context, header.getCode())) {
            return false;
        }

        InvHeaderDTO headerDTO = getByIdInternal(context, id);
        headerDTO.setStatus(ApplicationConstants.STATUS_APPROVED);
        markExecutionState(headerDTO, InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
        processSync(context, headerDTO, ApplicationConstants.STATUS_PENDING);
        return true;
    }

    private static void markExecutionState(InvHeaderDTO header, String key, String value) {
        Map<String, Object> data = header.getData() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(header.getData());
        data.put(key, value);
        header.setData(data);
    }

    private boolean isWmsRequestGR(InvHeader header) {
        return Objects.equals(header.getTransaction(), TransactionType.GR.getValue())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equals(header.getRefType());
    }

    private boolean isGiMaterial(InvHeader header) {
        return header != null && isGiMaterial(header.getTransType());
    }

    private boolean isGiMaterial(InvHeaderDTO header) {
        return header != null && isGiMaterial(header.getTransType());
    }

    private boolean isGiMaterial(String transType) {
        return ApplicationConstants.TransactionType.GI_MATERIAL.getValue()
                .equalsIgnoreCase(transType);
    }

    private boolean isGrMaterial(InvHeader header) {
        return header != null && isGrMaterial(header.getTransType());
    }

    private boolean isGrMaterial(InvHeaderDTO header) {
        return header != null && isGrMaterial(header.getTransType());
    }

    private boolean isGrMaterial(String transType) {
        return ApplicationConstants.TransactionType.GR_MATERIAL.getValue().equalsIgnoreCase(transType);
    }

    private boolean isProductionMaterial(InvHeader header) {
        return isGiMaterial(header) || isGrMaterial(header);
    }

    private boolean isGrProd(InvHeader header) {
        return header != null && isGrProd(header.getTransType());
    }

    private boolean isGrProd(InvHeaderDTO header) {
        return header != null && isGrProd(header.getTransType());
    }

    private boolean isGrProd(String transType) {
        return ApplicationConstants.TransactionType.GR_PROD.getValue().equalsIgnoreCase(transType);
    }

    private boolean isProductionLinked(InvHeader header) {
        return isProductionMaterial(header) || isGrProd(header);
    }

    // Lay tat ca production order cua phieu va tao Redis key theo thu tu on dinh.
    private void addProductionOrderLockKeys(
            RequestContext context,
            Long headerId,
            Set<String> lockKeys
    ) {
        findInvTransactions(context, headerId).stream()
                .map(InvTransaction::getPrdOrdId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .map(orderId -> RedisLockService.LockKeyBuilder.productionOrder(
                        context.getCompanyId(), orderId))
                .forEach(lockKeys::add);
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
                getCalculationHandlerFactory().calculateDetails(context, transaction, prevStatus, headerDTO, true);
            }
            // Chi ghi so tham chieu sau khi xu ly ton kho thanh cong.
            prdInvRefService.recordApproved(context, headerDTO);
            if (!isCancelDocument) headerWriter.post(context, headerDTO);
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
                // TRANSFER cũng phải đi qua calculation bên dưới: callback mới
                // đổi status trên DTO, chưa ghi tồn kho hay trạng thái xuống DB.
                boolean requestPickingGoodsIssue = TransactionType.GI.getValue().equals(transaction)
                        && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                        .equals(headerDTO.getRequestSourceType())
                        && getWmsGiExecutionPolicyService().requiresLocalPicking(context, headerDTO);
                if (requestPickingGoodsIssue) {
                    // GI này tham chiếu lượng đã Picking từ REQ-GI. Việc đủ hàng phải được
                    // xác nhận bằng issue-link/execution, không tìm lại tồn tự do của GI cũ.
                    getWmsTaskService().validatePickingCompletedForGi(context, code);
                } else if (TransactionType.GI.getValue().equals(transaction)
                        && getWmsGiExecutionPolicyService().requiresLocalPicking(context, headerDTO)) {
                    getWmsTaskService().validatePickingCompletedForGi(context, code);
                }

                calculateApprovedDocumentOnce(
                        getCalculationHandlerFactory(),
                        context,
                        transaction,
                        prevStatus,
                        headerDTO,
                        requestPickingGoodsIssue
                );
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

                if (requestPickingGoodsIssue) {
                    // Chỉ nhánh GI từ REQ-GI/Picking dispatch tồn vật lý đã được issue-link claim.
                    getWmsTaskService().dispatchPickingForGi(context, id, code);
                } else if (TransactionType.GI.getValue().equals(transaction)
                        && getWmsGiExecutionPolicyService().requiresLocalPicking(context, headerDTO)) {
                    // GI trực tiếp có Picking riêng vẫn giữ nguyên lifecycle cũ.
                    getWmsTaskService().dispatchPickingForGi(context, id, code);
                }

                if (TransactionType.GI.getValue().equals(transaction)
                        && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                        .equals(headerDTO.getRequestSourceType())) {
                    getItemWarehouseAllocationService().completeRequestGI(context, id);
                }
            }
            if (TransactionType.TRANSFER.getValue().equals(transaction)
                    && headerDTO.getData() != null
                    && InvHeader.WMS_TRANSFER_POSTED.equals(headerDTO.getData().get(InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY))) {
                getWmsTaskService().markTransferPosted(context, id);
            }
            // Ghi cung transaction voi ton kho; neu loi thi toan bo phe duyet rollback.
            prdInvRefService.recordApproved(context, headerDTO);
            if (!isCancelDocument) headerWriter.post(context, headerDTO);
        } catch (RuntimeException e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logSyncData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(e.getMessage());
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));
            log.error("---> InvHeaderService.processSync() ---> Error: {}", e.getMessage(), e);
            // Moi loi phe duyet phai quay lai bien transaction de rollback toan bo du lieu.
            throw e;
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
            // Log được lưu bằng transaction độc lập để không bị rollback theo
            // transaction cập nhật tồn/chứng từ khi quá trình đồng bộ thất bại.
            getLogSyncDataService().saveLog(logSyncData);
        }
    }

    static void calculateApprovedDocumentOnce(
            CalculationHandlerFactory calculationHandlerFactory,
            RequestContext context,
            String transaction,
            Integer prevStatus,
            InvHeaderDTO headerDTO,
            boolean requestPickingGoodsIssue
    ) {
        String calculationType = requestPickingGoodsIssue
                ? PickingGICalculationHandler.TYPE
                : transaction;
        // Caller gom marker/ledger rồi mới ghi đầu phiếu, GL chạy sau commit.
        AbstractCalculationHandler.SKIP_GL_SYNC.set(true);
        try {
            calculationHandlerFactory.calculateDetails(
                    context, calculationType, prevStatus, headerDTO, true);
        } finally {
            AbstractCalculationHandler.SKIP_GL_SYNC.remove();
        }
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

    private void validateTransaction(RequestContext context, InvHeader invHeader) {
        String trans = invHeader.getTransaction();
        String transType = invHeader.getTransType();
        Long cid = context.getCompanyId();
        Long headerId = invHeader.getId();
        Set<Long> itemIds = new HashSet<>();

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
                if (tx.getItemId() != null) itemIds.add(tx.getItemId());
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
            if (TransactionType.TRANSFER.getValue().equals(trans)
                    && ObjectUtils.isEmpty(invTransactions)) {
                throw new BusinessException(
                        ValidationCode.inv_header_validate_required_transaction);
            }
            List<LotTransaction> transferTransactions = findTransferTransactions(
                    context,
                    headerId
            );
            if (transferTransactions.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.inv_header_validate_required_transaction
                );
            }

            ValidationCode pairValidation = TransferPairValidator.validateEntities(
                    transferTransactions
            );
            if (pairValidation != null) {
                throw new BusinessException(pairValidation);
            }
            if (TransactionType.TRANSFER.getValue().equals(trans)) {
                Set<Long> transactionIds = invTransactions.stream()
                        .peek(tx -> {
                            if (tx.getItemId() != null) itemIds.add(tx.getItemId());
                        })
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
                        .peek(tx -> {
                            if (tx.getItemId() != null) itemIds.add(tx.getItemId());
                        })
                        .toList();

                if (ObjectUtils.isEmpty(lotTransactions)) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_lot_transaction
                    );
                }
            } else {
                List<InvTransaction> invTransactions = invTransactionRepo
                        .findByCompanyIdAndInvHeaderId(cid, headerId)
                        .peek(tx -> {
                            if (tx.getItemId() != null) itemIds.add(tx.getItemId());
                        })
                        .toList();

                List<LotTransaction> lotTransactions = lotTransactionRepo
                        .findByCompanyIdAndInvHeaderId(cid, headerId)
                        .peek(tx -> {
                            if (tx.getItemId() != null) itemIds.add(tx.getItemId());
                        })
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
        if (!itemIds.isEmpty()) getItemService().validateActiveItems(context, itemIds);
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

    /**
     * TRN chỉ còn được đọc cho lịch sử; mọi command mới phải dùng TRANSFER V2.
     */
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

    private void createSerial(RequestContext context, InvHeader invHeader) {
        serialFacade.create(context, invHeader);
    }

    private void updateSerial(RequestContext context, InvHeader invHeader) {
        serialFacade.update(context, invHeader);
    }

    private void cancelSerialDraft(RequestContext context, InvHeader header) {
        serialFacade.cancel(context, header);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> actionAttachment(Long cid, String uid, Map<String, Object> payload) {
        Long rootId = org.apache.commons.collections.MapUtils.getLong(payload, "rootId", 0L);
        if (CompareUtil.compare(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }
        InvHeader header = repo.findByCompanyIdAndId(cid, rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, rootId));

        List<ItemTransactionResponseDTO> details = invTransactionRepo.findByCompanyIdAndInvHeader(cid, rootId, null, -1)
                .map(ItemTransactionResponseDTO::of)
                .toList();

        getInvTransactionService().enrichItemTransactionResponseDTOs(RequestContext.of(cid, uid), details);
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

        int count = 0;
        for (ItemTransactionResponseDTO d : details) {
            Map<String, Object> row = new HashMap<>();
            row.put("no", ++count);
            row.put("itemName", d.getItemName() != null ? d.getItemName() : "");
            row.put("itemCode", d.getItemCode() != null ? d.getItemCode() : "");
            row.put("unitCode", d.getUnitName() != null ? d.getUnitName() : "");
            row.put("refQuantity", d.getPoQuantity() != null ? formatQuantity(d.getPoQuantity()) : "");
            row.put("quantity", d.getQuantity() != null ? formatQuantity(d.getQuantity()) : "");
            row.put("unitCost", d.getUnitCost() != null ? formatQuantity(d.getUnitCost()) : "");
            row.put("totalAmount", d.getTotalAmount() != null ? formatQuantity(d.getTotalAmount()) : "");
            row.put("siteName", d.getSiteName() != null ? d.getSiteName() : "");
            row.put("warehouseName", d.getWarehouseName() != null ? d.getWarehouseName() : "");
            row.put("locationPathName", d.getLocationPath() != null
                    ? d.getLocationPath() : d.getLocationName() != null
                    ? d.getLocationName() : "");
            row.put("accountDebitName", d.getDebit() != null ? d.getDebit() : "");
            row.put("accountCreditName", d.getCredit() != null ? d.getCredit() : "");

            totalAmount = totalAmount.add(d.getTotalAmount() != null ? d.getTotalAmount() : BigDecimal.ZERO);
            accountDebitName = d.getDebit() != null ? d.getDebit() : "";
            accountCreditName = d.getCredit() != null ? d.getCredit() : "";
            transactions.add(row);
        }

        String totalAmountText = NumberToWordsUtil.toVietnameseWords(totalAmount);

        Map<String, Object> props = new HashMap<>();
        props.put("companyName", companyName);
        props.put("createByOrgName", createByOrgName);

        props.put("documentDateDay", documentDateDay);
        props.put("documentDateMonth", documentDateMonth);
        props.put("documentDateYear", documentDateYear);
        props.put("documentNo", documentNo);

        props.put("description", description);

        props.put("accountDebitName", accountDebitName);
        props.put("accountCreditName", accountCreditName);

        // table
        props.put("transactions", transactions);

        props.put("totalAmount", formatQuantity(totalAmount));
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


}
