package com.xdp.inv.service;

import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.handler.import_data.ImportHandlerFactory;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class InvHeaderService {

    @Autowired
    private InvHeaderRepo repo;

    @Autowired
    private InvTransactionRepo invTransactionRepo;

    @Autowired
    private LotTransactionRepo lotTransactionRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

    @Autowired
    private ItemWarehouseRepo itemWarehouseRepo;

    @Autowired
    private LogSyncDataService logSyncDataService;

    @Autowired
    private TransactionTypeMappingService transactionTypeMappingService;

    @Autowired
    private SiteService siteService;

    @Autowired
    private ItemExchangeService itemExchangeService;

    @Autowired
    private WorkflowConfigService workflowConfigService;

    @Autowired
    private WorkflowService<InvHeader> workflowService;

    @Autowired
    private SupportService supportService;

    @Autowired
    private UnitSharedService unitSharedService;

    @Autowired
    private TransactionTypeSharedService transactionTypeSharedService;

    @Autowired
    private ItemClient itemClient;

    private ImportHandlerFactory getImportHandlerFactory() {
        return StaticContextAccessor.getBean(ImportHandlerFactory.class);
    }

    private CalculationHandlerFactory getCalculationHandlerFactory() {
        return StaticContextAccessor.getBean(CalculationHandlerFactory.class);
    }

    private InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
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
        dto.setExchangeRate(1.0);
        // Validate du lieu
        validate(context, dto, null, false);
        // Validate du lieu
        validateAndBindTransactionType(context, dto);
        dto.setCode(generateCode(context, dto));
        dto.setDocumentNo(generateDocumentNo(context));
        checkExists(context, dto);
        InvHeader entity = InvHeader.of(context, dto);

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, entity.getTransDate());

        // Xu ly tao cac danh sach lot transaction neu co
        if (ObjectUtils.isNotEmpty(dto.getLotTransactionDTOs())) {
            List<LotTransactionDTO> resultDTOs = getLotTransactionService().processSaveByAdjust(context, entity, dto.getLotTransactionDTOs());
            BigDecimal totalAmount = calculateTotalAmount(resultDTOs);
            entity.setTotalAmount(totalAmount.doubleValue());
        }
        entity = repo.save(entity);

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        return entity;
    }

    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderDTO dto) {
        InvHeader entity = findById(context, id);
        validate(context, dto, entity, true);

        // Cap nhap Site
        updateSite(context, entity, dto.getSiteId(), dto.getToSiteId());

        entity.update(context, dto);

        // Tao ma chung tu neu chua co
        if (ObjectUtils.isEmpty(dto.getDocumentNo())) {
            entity.setDocumentNo(generateDocumentNo(context));
        }

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, entity.getTransDate());

        // Luu mapping loai giao dich
        transactionTypeMappingService.processSave(context, entity);

        return repo.save(entity);
    }

    public void updateSite(RequestContext context, InvHeader entity, Long siteId, Long toSiteId) {
        if (entity == null || siteId == null) return;

        if (!ApplicationConstants.STATUS_NEW.equals(entity.getStatus())) return;

        if (Objects.equals(entity.getSiteId(), siteId)) return;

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
    }

    private void validateNotAllowChangeSite(InvHeader entity) {
        TransactionType headerTransType = TransactionType.fromValue(entity.getTransType());

        if (headerTransType == TransactionType.GR_PO ||
                headerTransType == TransactionType.GI_SO) {

            throw new BusinessException(
                    ValidationCode.inv_header_validate_not_change_site_id_with_trans_type.getMsg(),
                    headerTransType.getValue()
            );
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

        List<ItemWarehouse> itemWarehouses =
                getItemWarehouseService().restoreItemWarehouse(context, lotTransactions);

        if (!itemWarehouses.isEmpty()) {
            itemWarehouseRepo.saveAll(itemWarehouses);
        }

        lotTransactionRepo.deleteAll(lotTransactions);
    }

    private void handleGR(RequestContext context, InvHeader entity, Long siteId) {
        updateInvTransactions(context, entity, siteId);
    }

    private void handleGI(RequestContext context, InvHeader entity, Long siteId) {
        updateInvTransactions(context, entity, siteId);

        restoreAndDeleteLotTransactions(context, entity);

        entity.setTotalAmount(0d);
    }

    private void handleTRN(RequestContext context, InvHeader entity, Long siteId, Long toSiteId) {
        if (!Objects.equals(entity.getSiteId(), siteId) || !Objects.equals(entity.getToSiteId(), toSiteId)) {
            deleteLotTransactions(context, entity);
        }
    }

    private void handleADJ(RequestContext context, InvHeader entity, Long siteId) {
        ApplicationConstants.AdjustType adjustType =
                ApplicationConstants.AdjustType.fromValue(entity.getType());

        if (adjustType != ApplicationConstants.AdjustType.DIRECT) return;

        updateInvTransactions(context, entity, siteId);
        deleteLotTransactions(context, entity);
    }

    @Transactional
    public InvHeader cloneForMergeLot(RequestContext context, LotMaster lotMaster) {
        InvHeader header = InvHeader.cloneForLot(context, lotMaster);
        InvTransaction transaction = InvTransaction.cloneForLot(context, header, lotMaster);

        repo.save(header);
        invTransactionRepo.save(transaction);

        // Gan lai cho Lot
        lotMaster.setInvHeaderId(header.getId());
        lotMaster.setInvTransactionId(transaction.getId());

        return header;
    }

    @Transactional
    public void createCancelDocument(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        List<InvHeaderDTO> headerDTOs = getByIds(context, ids).toList();
        if (ObjectUtils.isEmpty(headerDTOs)) {
            throw new BusinessException(ValidationCode.not_found);
        }

        Set<String> transCodes = headerDTOs.stream().map(InvHeaderDTO::getTransCode).collect(Collectors.toSet());

        // Loai giao dich
        Map<String, TransactionTypeDTO> transactionTypeMap = supportService.getTransactionTypeMap(context, transCodes);

        List<InvTransactionDTO> invTransactionDTOs = getInvTransactionService().getListDTOByHeaderIds(context, ids);

        if (ObjectUtils.isEmpty(invTransactionDTOs)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        BasicInfoResponse resp = buildBasicInfoResponse(context, invTransactionDTOs);

        List<InvHeader> headers = new ArrayList<>();
        List<InvTransaction> invTransactions = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (InvHeaderDTO headerDTO : headerDTOs) {
            // Kiem tra loai giao dich (Phan he)
            TransactionTypeDTO typeDTO = transactionTypeMap.get(headerDTO.getTransCode());
            Long moduleId = Optional.ofNullable(typeDTO).map(TransactionTypeDTO::getModuleId).orElse(0L);
            if (!Objects.equals(ApplicationConstants.MODULE_ID.INV.v(), moduleId)) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_only_warehouse);
            }

            boolean isGR = TransactionType.GR.name().equalsIgnoreCase(headerDTO.getTransaction());
            boolean isGI = TransactionType.GI.name().equalsIgnoreCase(headerDTO.getTransaction());

            List<InvTransactionDTO> txDTOs = resp.getTransactionByHeader().get(headerDTO.getId());

            if (ObjectUtils.isEmpty(txDTOs)) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
            }

            InvHeader cancelHeader = InvHeader.ofDocumentCancel(context, headerDTO);
            cancelHeader.setCode(generateCode(context, headerDTO));
            headers.add(cancelHeader);

            // InvTransactions + LotTransactions
            for (InvTransactionDTO transactionDTO : txDTOs) {
                // Validate
                if (isGR) validateGR(context, transactionDTO, resp);
                if (isGI) validateGI(transactionDTO, resp);

                // Build InvTransaction cancel
                InvTransaction invTx = InvTransaction.ofDocumentCancel(context, cancelHeader, transactionDTO);
                invTransactions.add(invTx);

                // Build LotTransaction (chi GI)
                if (isGI) {
                    transactionDTO.getLotTransactions().stream()
                            .map(lotDTO -> LotTransaction.ofDocumentCancel(context, cancelHeader, invTx, lotDTO))
                            .forEach(lotTransactions::add);
                }
            }
        }

        if (ObjectUtils.isEmpty(headers) && ObjectUtils.isEmpty(invTransactions)) {
            throw new BusinessException(ValidationCode.not_found_data_save);
        }

        repo.saveAll(headers);
        invTransactionRepo.saveAll(invTransactions);

        if (ObjectUtils.isNotEmpty(lotTransactions)) {
            lotTransactionRepo.saveAll(lotTransactions);
        }
    }

    private void checkCancelDocument(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header)) {
            return;
        }

        if (ObjectUtils.isEmpty(header) || !ValidateUtils.isCancelDocument(header.getTransaction(), header.getRefType())) {
            return;
        }

        Long id = Optional.ofNullable(header.getId()).orElse(0L);

        List<InvTransactionDTO> txs = getInvTransactionService().getListDTOByHeaderIds(context, Set.of(id));

        if (ObjectUtils.isEmpty(txs)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        BasicInfoResponse resp = buildBasicInfoResponse(context, txs);

        boolean isGR = TransactionType.GR.name().equalsIgnoreCase(header.getTransaction());

        boolean isGI = TransactionType.GI.name().equalsIgnoreCase(header.getTransaction());

        for (InvTransactionDTO tx : txs) {
            if (isGR) validateGR(context, tx, resp);
            if (isGI) validateGI(tx, resp);
        }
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
    public InvHeaderDTO getById(RequestContext context, Long id) {
        return repo.getById(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeaderDTO.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<InvHeaderDTO> getByIds(RequestContext context, Set<Long> ids) {
        return repo.getByIds(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public Stream<InvHeader> findByIds(RequestContext context, Set<Long> ids) {
        return repo.findByIds(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public Page<InvHeader> search(RequestContext context, InvHeaderSearch search, Pageable pageable) {
        // Validate search parameters
        InvHeaderSearch.setDefaultData(search);
        if (CompareUtil.compare(search.getStatusWork(), -1)) {
            return repo.searchAll(
                    context.getCompanyId(), context.getRequester(), search.getKeyword(),
                    search.getTransactions(), search.getTranTypes(), search.getCreators(),
                    search.getFromDocumentDate(), search.getToDocumentDate(),
                    search.isCheckFromDate(), search.isCheckToDate(), search.getStatuses(), pageable
            );
        }
        return repo.searchWithTask(
                context.getCompanyId(), context.getRequester(), search.getKeyword(),
                search.getTransactions(), search.getTranTypes(), search.getCreators(),
                search.getFromDocumentDate(), search.getToDocumentDate(),
                search.isCheckFromDate(), search.isCheckToDate(), search.getStatuses(),
                search.getStatusWork(), pageable
        );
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

        Double totalAmount = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId(), ignoreTransactionIds)
                .map(item -> {
                    double quantity = Optional.ofNullable(item.getQuantity()).orElse(0.0);
                    double unitCost = Optional.ofNullable(item.getUnitCost()).orElse(0.0);
                    return quantity * unitCost;
                })
                .reduce(0.0, Double::sum);

        header.setTotalAmount(totalAmount);

        repo.save(header);
    }

    @Transactional
    public InvHeader startRequest(RequestContext context, Long id) {
        InvHeader invHeader = findById(context, id);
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

        String entity = Pattern.compile("(?=\\p{Upper})").splitAsStream(InvHeader.class.getSimpleName()).map(String::toLowerCase).collect(Collectors.joining("_"));
        WorkflowConfig workflowConfig = workflowConfigService.findByEntityAndType(context, entity, invHeader.getTransType());
        if (StringUtils.isEmpty(workflowConfig.getWorkflowCode())) {
            throw new BusinessException(ValidationCode.not_found_config_workflow);
        }
        workflowService.startRequest(invHeader, context.getCompanyId(), context.getRequester(), entity, invHeader.getTransCode(), workflowConfig.getWorkflowCode(), invHeader.getCode(), context.getLocale());
        invHeader.setStatus(ApplicationConstants.STATUS_PENDING);
        invHeader.setModifiedDate(new Date());
        return repo.save(invHeader);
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

        List<InvTransaction> invTransactions = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), entity.getId())
                .toList();

        Set<Integer> validStatus = Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING);
        if (validStatus.contains(entity.getStatus()) && ObjectUtils.isNotEmpty(invTransactions)) {
            // Huy nghiep vu: Nhap, Xuat, Dieu chuyen, Dieu chinh
            InvHeaderDTO headerDTO = MapperUtils.copy(entity, new InvHeaderDTO());
            getCalculationHandlerFactory().cancel(context, headerDTO.getTransaction(), headerDTO.getStatus(), headerDTO, true);
        }

        if (Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            entity.setStatus(processStatus);
            repo.save(entity);
            return entity;
        }

        InvHeader result = workflowService.cancelRequest(entity, context.getCompanyId(), context.getRequester());
        result.setStatus(processStatus);
        repo.save(result);

        return result;
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long id = Optional.ofNullable(request.getRootId()).orElse(0L);
        if (CompareUtil.compare(id, 0L)) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        InvHeaderDTO headerDTO = getById(context, id);

        // Trang thai cu
        Integer prevStatus = headerDTO.getStatus();

        // Kiem tra chan ky
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, headerDTO.getTransDate());

        if (!CompareUtil.compare(headerDTO.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        headerDTO.setStatus(status);
        headerDTO.setModifiedDate(new Date());

        // Xu ly Phe duyet du lieu
        if (status.equals(ApplicationConstants.STATUS_APPROVED)) {
            processSync(context, headerDTO, prevStatus);
        }
    }

    private void processSync(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        String transaction = headerDTO.getTransaction();
        String refType = headerDTO.getRefType();
        String code = headerDTO.getCode();
        Long id = headerDTO.getId();

        // Xu ly luu log
        Date start = new Date();
        String method = "InvHeaderService.finishRequest() ---> Type: " + transaction;
        LogSyncData logSyncData = LogSyncData.of(context, code, method, transaction, ApplicationConstants.LogSyncDataStatus.INIT.name());
        boolean hasError = false;
        try {
            boolean isCancelDocument = ValidateUtils.isCancelDocument(transaction, refType);

            if (isCancelDocument) {
                throw new BusinessException("Chưa có luồng hủy chứng từ");
            } else {
                // Xu ly cac Giao dich: GI, GR (Lien quan den ItemWarehouse, ItemSite)
                // Xu ly cac Giao dich: Dieu chinh, Dieu chuyen (Lien quan den LotTransaction, LotMaster, LotHistory)
                getCalculationHandlerFactory().calculate(context, transaction, prevStatus, headerDTO, true);
                // Gui sang ERP GL, da xu ly theo cau hinh ItemSite config ben trong ham
                StaticContextAccessor.getBean(IntegrationService.class).syncErpGL(context, id);
            }
        } catch (Exception e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logSyncData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(e.getMessage());
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));
            log.error("---> InvHeaderService.processSync() ---> Error: {}", e.getMessage(), e);
        } finally {
            Date end = new Date();
            logSyncData.setEndDate(end);
            logSyncData.setTimeSync((end.getTime() - start.getTime()) / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(context.getRequester());

            if (!hasError) {
                logSyncData.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }

            logSyncDataService.saveLog(logSyncData);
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

        boolean isTransfer =
                TransactionType.TRANSFER.name().equals(trans);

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
                if (ObjectUtils.isEmpty(tx.getWarehouseId()) || ObjectUtils.isEmpty(tx.getLocationId())) {
                    throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_id);
                }
            });
        }

        // TRANSFER ---> Can co lotTransaction
        if (isTransfer) {
            lotTransactionRepo.findByCompanyIdAndInvHeaderId(cid, headerId)
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ValidationCode.inv_header_validate_required_transaction));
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

    public Map<String, Object> validate(RequestContext context, InvHeaderDTO dto) {
        Map<String, Object> errors = new ConcurrentHashMap<>();
        if (dto.getSiteId() == null) {
            errors.put("siteId", MessageContext.getMessage(ValidationCode.inv_header_validate_required_site_id.getMsg()));
        }
        if (dto.getCurrency() == null) {
            errors.put("currency", MessageContext.getMessage(ValidationCode.inv_header_currency_required.getMsg()));
        }
        if (dto.getTransCode() == null) {
            errors.put("transCode", MessageContext.getMessage(ValidationCode.inv_header_currency_required.getMsg()));
        }
        if (dto.getPeriod() == null) {
            errors.put("period", MessageContext.getMessage(ValidationCode.period_required.getMsg()));
        }
        if (dto.getTotalAmount() == null) {
            errors.put("totalAmount", MessageContext.getMessage(ValidationCode.period_required.getMsg()));
        }
        return errors;
    }

    @Transactional(readOnly = true)
    public List<InvHeaderBatch> export(RequestContext context, InvHeaderSearch search) {
        InvHeaderSearch.setDefaultData(search);
        List<InvHeader> invHeaders;
        Set<Long> ids = search.getIds();
        if (search.getIds() != null && !search.getIds().isEmpty()) {
            invHeaders = repo.findByCompanyIdAndIdIn(context.getCompanyId(), search.getIds()).toList();
        } else {
            if (CompareUtil.compare(search.getStatusWork(), -1)) {
                invHeaders = repo.searchAll(
                        context.getCompanyId(), context.getRequester(), search.getKeyword(),
                        search.getTransactions(), search.getTranTypes(), search.getCreators(),
                        search.getFromDocumentDate(), search.getToDocumentDate(),
                        search.isCheckFromDate(), search.isCheckToDate(), search.getStatuses()
                );
            } else {
                invHeaders = repo.searchWithTask(
                        context.getCompanyId(), context.getRequester(), search.getKeyword(),
                        search.getTransactions(), search.getTranTypes(), search.getCreators(),
                        search.getFromDocumentDate(), search.getToDocumentDate(),
                        search.isCheckFromDate(), search.isCheckToDate(), search.getStatuses(),
                        search.getStatusWork()
                );
            }
            if (invHeaders != null && !invHeaders.isEmpty()) {
                ids = new HashSet<>(invHeaders.stream().map(InvHeader::getId).toList());
            }
        }
        Map<Long, List<ItemTransactionResponse>> items = getItemTransactionService().getByHeaders(context, ids);
        return InvHeaderBatch.of(invHeaders, items);
    }

    private void validate(RequestContext context, InvHeaderDTO dto, InvHeader entity, boolean isUpdate) {
        validateRequired(context, dto.getSiteId(), dto.getTransCode(), dto.getTransDate(), dto.getDocumentDate(), dto.getCurrency(), dto.getPeriod(), dto.getInvoiceNo());

        if (isUpdate) {
            if (!Objects.equals(dto.getCode(), entity.getCode())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_code);
            }
            if (!Objects.equals(dto.getTransCode(), entity.getTransCode())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_trans_code);
            }
            /*if (!Objects.equals(dto.getSiteId(), entity.getSiteId())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_site_id);
            }*/
            /*if (ObjectUtils.isNotEmpty(dto.getToSiteId()) && !Objects.equals(dto.getToSiteId(), entity.getToSiteId())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_change_to_site_id);
            }*/
        }
    }

    private void validate(RequestContext context, InvHeader entity) {
        validateRequired(context, entity.getSiteId(), entity.getTransCode(), entity.getTransDate(), entity.getDocumentDate(), entity.getCurrency(), entity.getPeriod(), entity.getInvoiceNo());
    }

    private void validateRequired(RequestContext context, Object siteId, Object transCode, Object transDate, Object documentDate, Object currency, Object period, Object invoiceNo) {
        if (ObjectUtils.isEmpty(transCode)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_trans_code);
        }

        String transaction = transCode.toString().split("-")[0];

        Set<String> allowedTransactions = Set.of(
                TransactionType.GI.name(),
                TransactionType.GR.name()
        );

        if (allowedTransactions.contains(transaction)) {
            if (ObjectUtils.isEmpty(siteId)) {
                throw new BusinessException(ValidationCode.inv_header_validate_required_site_id);
            }

            // Kiem tra ton tai SiteId
            siteService.findById(context, Long.valueOf(siteId.toString()));
        }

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
    }

    public BigDecimal calculateTotalAmount(List<LotTransactionDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs)) return BigDecimal.ZERO;

        return DTOs.stream()
                .filter(Objects::nonNull)
                .map(dto -> {
                    Double inputQuantity = dto.getQuantity();
                    Double inputUnitCost = dto.getUnitCost();

                    BigDecimal qty = inputQuantity == null
                            ? BigDecimal.ZERO
                            : BigDecimal.valueOf(Math.abs(inputQuantity));

                    BigDecimal unitCost = inputUnitCost == null
                            ? BigDecimal.ZERO
                            : BigDecimal.valueOf(inputUnitCost);

                    return qty.multiply(unitCost);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // .setScale(2, RoundingMode.HALF_UP);
    }

    public String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType())
        );
    }

    public String generateDocumentNo(RequestContext context) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                "document_no"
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

    private BasicInfoResponse buildBasicInfoResponse(
            RequestContext context,
            Collection<InvTransactionDTO> transactions
    ) {
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        transactions.forEach(transaction -> {
            Optional.ofNullable(transaction.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(transaction.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(transaction.getWarehouseId()).ifPresent(warehouseIds::add);
        });

        // Thong tin Lo
        Map<Long, LotMasterDTO> lotMasterMap =
                lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), Set.of(-1L),
                        itemIds, siteIds, warehouseIds,
                        ApplicationConstants.ENTITY_ACTIVE
                ).collect(Collectors.toMap(LotMasterDTO::getId, Function.identity()));

        // Thong tin Hang hoa
        Map<Long, ItemDTO> itemMap = itemClient.getMapByIds(context, itemIds);

        // Thong tin giao dich
        Map<Long, List<InvTransactionDTO>> transactionByHeader =
                transactions.stream().collect(Collectors.groupingBy(InvTransactionDTO::getInvHeaderId));

        return BasicInfoResponse.builder()
                .transactionByHeader(transactionByHeader)
                .lotMasterMap(lotMasterMap)
                .itemMap(itemMap)
                .build();
    }

    private void validateGR(
            RequestContext context,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(transaction.getLotId()))
                .orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));

        ItemDTO item = resp.getItemMap().getOrDefault(transaction.getItemId(), new ItemDTO());

        if (ObjectUtils.isEmpty(item.getUnit())) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
        }

        double baseQty = Objects.equals(item.getUnit(), transaction.getUnit())
                ? transaction.getQuantity()
                : itemExchangeService.convertQuantity(
                context,
                transaction.getItemId(),
                transaction.getUnit(),
                item.getUnit(),
                transaction.getQuantity()
        );

        if (lot.getAvailable() < baseQty) {
            throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
        }
    }

    private void validateGI(
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        List<LotTransactionDTO> lots = transaction.getLotTransactions();
        if (ObjectUtils.isEmpty(lots)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        for (LotTransactionDTO lotTx : lots) {
            LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(lotTx.getLotId()))
                    .orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));

            if (lot.getQuantity() < lotTx.getQuantity()) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
            }
        }
    }

}
