package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.service.TransactionTypeMappingService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvHeaderMobileService {

    final InvTransactionRepo invTransactionRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvHeaderRepo repo;
    final MdInventoryCatalog mdCatalog;
    final InvHeaderWriter headerWriter;
    final UnitSharedService unitSharedService;
    final SupportService supportService;
    final TransactionTypeMappingService transactionTypeMappingService;
    final TransactionTypeSharedService transactionTypeSharedService;
    final WorkflowService workflowService;
    final SerialFacade serialFacade;

    @Transactional
    public InvHeader cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);

        // Validate trang thai
        ValidateUtils.validateStatusCancel(processStatus);

        InvHeader entity = repo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, rootId));
        headerWriter.snapshot(entity);

        // Trang thai truoc do
        Integer prevStatus = entity.getStatus();

        List<InvTransaction> invTransactions = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), entity.getId())
                .toList();

        if (shouldProcessBusinessCancel(entity, prevStatus, invTransactions)) {
            // Xu ly Huy giao dich GI, Hoan lai so luong giu kho
            if (Objects.equals(entity.getTransaction(), ApplicationConstants.TransactionType.GI.getValue())) {
                getItemWarehouseAllocationService().cancelAllocation(context, entity.getId());
            }
        }

        if (Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            entity.setStatus(processStatus);
            headerWriter.update(context, entity);
            return entity;
        }

        String entityName = StringUtils.toEntityName(InvHeader.class);
        String rootType = ApplicationConstants.WorkflowRootType.resolveFromTransType(
                entity.getTransType(), entity.getTransaction());
        workflowService.cancelRequest(context, entity.getId(), entityName, rootType);
        entity.setStatus(processStatus);
        headerWriter.update(context, entity);

        return entity;
    }

    @Transactional
    public InvHeader startRequest(RequestContext context, Long id) {
        InvHeader invHeader = findById(context, id);
        validate(context, invHeader);

        if (!Objects.equals(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_init);
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, invHeader.getTransDate());

        // Validate giao dich
        validateTransaction(context, invHeader);

        // Kiem tra du lieu Huy chung tu
        checkCancelDocument(context, invHeader);

        // Dong bo cau hinh serial Item lan cuoi va dong bang tren transaction.
        serialFacade.prepareForSubmission(context, invHeader);

        // Xu ly Giu so luong Ton kho, Cap nhap gia cho Giao dich GI
        if (Objects.equals(invHeader.getTransaction(), ApplicationConstants.TransactionType.GI.getValue())) {
            getItemWarehouseAllocationService().processGI(context, invHeader);
        }

        // Kiem tra chan trung lap / dieu chuyen am cho giao dich TRN
        if (Objects.equals(invHeader.getTransaction(), ApplicationConstants.TransactionType.TRN.getValue())) {
            validatePendingLotAvailableForTransfer(context, invHeader);
        }

        String entity = StringUtils.toEntityName(InvHeader.class);
        String rootType = ApplicationConstants
                .WorkflowRootType
                .resolveFromTransType(invHeader.getTransType(), invHeader.getTransaction());

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(invHeader).getMap());
        workflowService.startRequest(context, invHeader.getId(), entity, rootType, invHeader.getCode(), variables);
        invHeader.setStatus(ApplicationConstants.STATUS_PENDING);
        invHeader.setModifiedDate(Instant.now());
        return headerWriter.update(context, invHeader);
    }

    public TaskCountResponse countTask(RequestContext context, String transaction) {
        if (ObjectUtils.isEmpty(transaction)) {
            return null;
        }
        Set<String> transactions =
                Objects.equals(ApplicationConstants.TransactionType.ADJ.getValue(), transaction.toUpperCase())
                        ? Set.of(ApplicationConstants.TransactionType.ADJ_IN.getValue(),
                        ApplicationConstants.TransactionType.ADJ_OUT.getValue())
                        : Set.of(transaction);

        return repo.countTaskSummary(context.getCompanyId(), context.getRequester(), transactions,
                mdCatalog.readAllSiteIds(context, repo.findReadSiteIds(context.getCompanyId(), transactions)));
    }

    @Transactional(readOnly = true)
    public InvHeaderDTO getById(RequestContext context, Long id) {
        return repo.getById(context.getCompanyId(), id)
                .map(this::enrichWorkflowConfig)
                .orElseThrow(() -> new EntityNotFoundException(InvHeaderDTO.class, id));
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

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        return headerWriter.insert(context, entity);
    }

    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderDTO dto) {
        InvHeader entity = findById(context, id);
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

        return headerWriter.update(context, entity);
    }

    @Transactional(readOnly = true)
    public InvHeader findById(RequestContext context, Long id) {
        InvHeader header = repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
        headerWriter.snapshot(header);
        return header;
    }

    public String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                null,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType())
        );
    }

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, InvHeaderDTO dto) {
        if (StringUtils.isNotEmpty(dto.getCode())) {
            boolean exists = repo.existsAllByCompanyIdAndCode(context.getCompanyId(), dto.getCode());
            if (exists) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
            }
        }
    }

    public String generateDocumentNo(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                "document_no",
                Map.of(ApplicationConstants.GenCodeType.INV.getValue(), dto.getTransaction())
        );
    }

    private void validateAndBindTransactionType(RequestContext context, InvHeaderDTO dto) {
        TransactionTypeDTO typeDTO = transactionTypeSharedService.getByCode(
                context.getCompanyId(),
                context.getRequester(),
                dto.getTransCode()
        );

        if (ObjectUtils.isEmpty(typeDTO)) {
            throw new BusinessException(ApplicationConstants
                    .ValidationCode.inv_header_validate_not_found_transaction_type);
        }

        String type = typeDTO.getType();
        if (StringUtils.isBlank(type)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_found_trans_code);
        }

        dto.setTransType(type);
    }

    private void validate(RequestContext context, InvHeaderDTO dto, InvHeader entity, boolean isUpdate) {
        validateRequired(context,
                dto.getTransCode(),
                dto.getTransDate(),
                dto.getDocumentDate(),
                dto.getCurrency(),
                dto.getPeriod(),
                dto.getInvoiceNo());

        if (isUpdate) {
            if (!Objects.equals(dto.getCode(), entity.getCode())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_change_code);
            }
            if (!Objects.equals(dto.getTransCode(), entity.getTransCode())) {
                throw new BusinessException(ApplicationConstants
                        .ValidationCode.inv_header_validate_not_change_trans_code);
            }
        }
    }

    private void validateRequired(RequestContext context,
                                  Object transCode,
                                  Object transDate,
                                  Object documentDate,
                                  Object currency,
                                  Object period,
                                  Object invoiceNo) {
        if (ObjectUtils.isEmpty(transCode)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_trans_code);
        }

        if (ObjectUtils.isEmpty(transDate)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_trans_date);
        }
        if (ObjectUtils.isEmpty(documentDate)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_document_date);
        }
        if (ObjectUtils.isEmpty(currency)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_currency);
        }
        if (ObjectUtils.isEmpty(period)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_period);
        }
        if (ObjectUtils.isNotEmpty(invoiceNo) && invoiceNo.toString().length() > 255) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_max_length_invoice_no);
        }
    }

    private void validate(RequestContext context, InvHeader entity) {
        validateRequired(context,
                entity.getTransCode(),
                entity.getTransDate(),
                entity.getDocumentDate(),
                entity.getCurrency(),
                entity.getPeriod(),
                entity.getInvoiceNo());
    }

    private void validateTransaction(RequestContext context, InvHeader invHeader) {
        String trans = invHeader.getTransaction();
        String transType = invHeader.getTransType();
        Long cid = context.getCompanyId();
        Long headerId = invHeader.getId();

        // Dieu kien nhom
        boolean isGRorGI =
                ApplicationConstants.TransactionType.GR.name().equals(trans) ||
                        ApplicationConstants.TransactionType.GI.name().equals(trans);

        boolean isTransfer =
                ApplicationConstants.TransactionType.TRANSFER.name().equals(trans);

        boolean isAdj =
                ApplicationConstants.TransactionType.ADJ_IN.getValue().equals(transType) ||
                        ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transType);

        // GR, GI ---> Can co invTransaction
        if (isGRorGI) {
            List<InvTransaction> invTransactions = getInvTransactionService().findByHeaderId(context, headerId);
            if (ObjectUtils.isEmpty(invTransactions)) {
                throw new BusinessException(ApplicationConstants
                        .ValidationCode.inv_header_validate_required_transaction);
            }
            invTransactions.forEach(tx -> {
                if (ObjectUtils.isEmpty(tx.getItemId())
                        || ObjectUtils.isEmpty(tx.getSiteId())
                        || ObjectUtils.isEmpty(tx.getWarehouseId())) {
                    throw new BusinessException(ApplicationConstants
                            .ValidationCode.inv_header_validate_required_warehouse_code);
                }
            });
        }

        // TRANSFER ---> Can co lotTransaction
        if (isTransfer) {
            lotTransactionRepo.findByCompanyIdAndInvHeaderId(cid, headerId)
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ApplicationConstants.ValidationCode.inv_header_validate_required_transaction));
        }

        if (isAdj) {
            if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(invHeader.getType())) {
                List<LotTransaction> lotTransactions = lotTransactionRepo
                        .findByCompanyIdAndInvHeaderId(cid, headerId)
                        .toList();

                if (ObjectUtils.isEmpty(lotTransactions)) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.inv_header_validate_required_lot_transaction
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
                            ApplicationConstants.ValidationCode.inv_header_validate_required_transaction
                    );
                }
                if (ObjectUtils.isEmpty(lotTransactions)) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.inv_header_validate_required_lot_transaction
                    );
                }
                if (invTransactions.size() != lotTransactions.size()) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.inv_header_validate_not_equals_transaction
                    );
                }
            }
        }
    }

    private void checkCancelDocument(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header) ||
                !ValidateUtils.isCancelDocument(header.getTransaction(), header.getRefType())) {
            return;
        }

        DocumentHandler handler = getDocumentHandlerFactory().get(header.getTransaction());
        handler.checkValidate(context, header);
    }

    private DocumentHandlerFactory getDocumentHandlerFactory() {
        return StaticContextAccessor.getBean(DocumentHandlerFactory.class);
    }

    private ItemWarehouseAllocationService getItemWarehouseAllocationService() {
        return StaticContextAccessor.getBean(ItemWarehouseAllocationService.class);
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
        com.xdp.inv.repository.LotMasterRepo lotMasterRepo = StaticContextAccessor
                .getBean(com.xdp.inv.repository.LotMasterRepo.class);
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

        // 4. Validate without N+1 query loop calls
        for (LotTransaction lt : currentLotTransactions) {
            if (!Objects.equals(lt.getRefType(), ApplicationConstants.TransferType.SOURCE.getValue())) {
                continue;
            }

            Long lotId = lt.getLotId();
            if (lotId == null) {
                continue;
            }

            LotMaster lotMaster = lotMasterMap.get(lotId);
            if (lotMaster == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot);
            }

            BigDecimal pendingQty = pendingQtyMap.getOrDefault(lotId, BigDecimal.ZERO);
            BigDecimal totalRequestedQty = pendingQty
                    .add(Optional.ofNullable(lt.getQuantity()).orElse(BigDecimal.ZERO));

            if (totalRequestedQty.compareTo(Optional.ofNullable(lotMaster.getAvailable())
                    .orElse(BigDecimal.ZERO)) > 0) {
                throw new BusinessException(ApplicationConstants
                        .ValidationCode.lot_transaction_validate_insufficient_availability);
            }
        }
    }

    private InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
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

    private InvHeaderDTO enrichWorkflowConfig(InvHeaderDTO dto) {
        if (dto == null) {
            return null;
        }
        dto.buildConfigWorkflow();
        return dto;
    }

}
