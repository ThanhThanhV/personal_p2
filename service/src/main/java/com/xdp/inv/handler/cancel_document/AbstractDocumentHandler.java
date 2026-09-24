package com.xdp.inv.handler.cancel_document;

/**
 * LUONG HUY CHUNG TU V1 DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG CHI SU DUNG LUONG HUY CHUNG TU PHIEN BAN 2.
 *
 *
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_invoice.sdk.api.SharedInvoiceAPI;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @deprecated Luồng hủy cũ tổng hợp dữ liệu theo code qua {@code BasicInfoResponse}
 * và tự ghi/cập nhật snapshot. Dùng {@link com.xdp.inv.handler.cancel_document.process.AbstractDocumentHandlerV2}.
 * /
@Slf4j
@Deprecated
public abstract class AbstractDocumentHandler implements DocumentHandler {

    @Autowired
    protected InvHeaderRepo invHeaderRepo;

    @Autowired
    protected InvTransactionRepo invTransactionRepo;

    @Autowired
    protected InvAccountingRepo invAccountingRepo;

    @Autowired
    protected LotTransactionRepo lotTransactionRepo;

    @Autowired
    protected LotMasterRepo lotMasterRepo;

    @Autowired
    protected LotMasterCustomRepo lotMasterCustomRepo;

    @Autowired
    protected LotHistoryCustomRepo lotHistoryCustomRepo;

    @Autowired
    protected ItemWarehouseRepo itemWarehouseRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;

    @Autowired
    protected ItemSiteRepo itemSiteRepo;

    @Autowired
    protected ItemSiteHistoryRepo itemSiteHistoryRepo;

    @Autowired
    protected ItemSiteCustomRepo itemSiteCustomRepo;

    @Autowired
    protected ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

    @Autowired
    protected ItemClient itemClient;

    @Autowired
    protected ConfigService configService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected IntegrationService integrationService;

    @Autowired
    protected AccountUsageValidator accountUsageValidator;

    @Autowired
    protected PoReceivingBalanceService poReceivingBalanceService;

    @Autowired
    protected SharedRefUsagePoAPI sharedRefUsagePoAPI;

    @Autowired
    protected SharedGrHeaderAPI sharedGrHeaderAPI;

    @Autowired
    protected SharedInvoiceAPI sharedInvoiceAPI;

    protected InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    protected InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    protected InvAccountingService getInvAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
    }

    protected ItemWarehouseService getItemWarehouseService() {
        return StaticContextAccessor.getBean(ItemWarehouseService.class);
    }

    protected ItemSiteService getItemSiteService() {
        return StaticContextAccessor.getBean(ItemSiteService.class);
    }

    protected ItemExchangeService getItemExchangeService() {
        return StaticContextAccessor.getBean(ItemExchangeService.class);
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> AbstractDocumentHandler.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public void checkValidate(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found);
        }

        InvHeaderDTO dto = MapperUtils.copy(header, new InvHeaderDTO());

        Long id = Optional.ofNullable(header.getId()).orElse(0L);

        List<InvTransactionDTO> transactionDTOs =
                getInvTransactionService().getListDTOByHeaderIds(context, Set.of(id));

        if (ObjectUtils.isEmpty(transactionDTOs)) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_not_found_transaction
            );
        }

        BasicInfoResponse resp = buildBasicInfoResponse(context, List.of(dto), transactionDTOs);
        validateHeader(dto, resp, false);

        int count = 1;
        for (InvTransactionDTO transactionDTO : transactionDTOs) {
            transactionDTO.setHeaderCode(header.getCode());
            validateRow(context, count, dto, transactionDTO, resp);
            count++;
        }
    }

    @Override
    @Transactional
    public void create(RequestContext context, List<InvHeaderDTO> headerDTOs, String action) {
        Set<Long> ids = new HashSet<>();
        Set<String> codes = new HashSet<>();
        Set<String> transCodes = new HashSet<>();

        headerDTOs.forEach(headerDTO -> {
            // Dau nay chua co API xu lieu nhieu, tam thoi for call service
            supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, headerDTO.getTransDate());
            Optional.ofNullable(headerDTO.getId()).ifPresent(ids::add);
            Optional.ofNullable(headerDTO.getCode()).ifPresent(codes::add);
            Optional.ofNullable(headerDTO.getTransCode()).ifPresent(transCodes::add);
        });

        log.info("---> CancelDocument.create() ---> Start | type={} companyId={} action={} " +
                        "sourceHeaderIds={} sourceHeaderCodes={}",
                getType(), context.getCompanyId(), action, ids, codes);

        List<InvTransactionDTO> transactions = getInvTransactionService().getListDTOByHeaderIds(context, ids);

        if (ObjectUtils.isEmpty(transactions)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        BasicInfoResponse resp = buildBasicInfoResponse(context, codes, transCodes, transactions, action);

        DocumentResult result = processBuild(context, headerDTOs, resp);

        log.info("---> CancelDocument.create() ---> Built | type={} companyId={} cancelHeaders={} " +
                        "cancelTransactions={} accountings={} lotTransactions={}",
                getType(), context.getCompanyId(), result.getHeaders().size(),
                result.getTransactions().size(), result.getAccountings().size(),
                result.getLotTransactions().size());

        saveAll(context, result);
        log.info("---> CancelDocument.create() ---> Saved | type={} companyId={} cancelHeaderIds={} cancelHeaderCodes={}",
                getType(), context.getCompanyId(),
                result.getHeaders().stream().map(InvHeader::getId).toList(),
                result.getHeaders().stream().map(InvHeader::getCode).toList());
    }

    protected void validateIds(Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            throw new BusinessException(ValidationCode.request_required);
        }
    }

    protected void validateHeaders(List<InvHeaderDTO> headerDTOs) {
        if (CollectionUtils.isEmpty(headerDTOs)) {
            throw new BusinessException(ValidationCode.request_required);
        }
    }

    protected void validateHeader(InvHeaderDTO headerDTO, BasicInfoResponse resp, boolean isCreate) {
        TransactionTypeDTO transactionTypeDTO = resp.getTransactionTypeMap().get(headerDTO.getTransCode());
        if (ObjectUtils.isEmpty(transactionTypeDTO)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction_type);
        }

        Long expectedModuleId = Objects.equals(
                headerDTO.getApplication(),
                ApplicationConstants.Application.scm_po_service.getValue()
        )
                ? ApplicationConstants.MODULE_ID.PO.v()
                : ApplicationConstants.MODULE_ID.INV.v();

        if (!Objects.equals(transactionTypeDTO.getModuleId(), expectedModuleId)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_only_warehouse);
        }

        if (isCreate
                && ObjectUtils.isNotEmpty(headerDTO.getRefCode())
                && Objects.equals(headerDTO.getRefType(), RefType.DOCUMENT_CANCEL.getValue())) {

            throw new BusinessException(
                    ValidationCode.inv_header_validate_not_action_transaction_canceled);
        }
    }

    protected abstract boolean isIncrease();

    protected abstract void validateRow(
            RequestContext context,
            int count,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    );

    @Transactional(readOnly = true)
    protected List<InvHeaderDTO> loadHeaders(RequestContext context, Set<Long> ids) {
        return invHeaderRepo.getByIds(context.getCompanyId(), ids).toList();
    }

    protected DocumentResult processBuild(
            RequestContext context,
            List<InvHeaderDTO> headerDTOs,
            BasicInfoResponse resp
    ) {
        DocumentResult result = new DocumentResult();

        for (InvHeaderDTO headerDTO : headerDTOs) {
            // Validate
            validateHeader(headerDTO, resp, true);

            // Tao Header
            InvHeader cancelHeader = InvHeader.ofDocumentCancel(context, headerDTO);

            // Gen Code
            cancelHeader.setCode(getInvHeaderService().generateCancelCode(context, headerDTO));

            result.getHeaders().add(cancelHeader);

            List<InvTransactionDTO> transactions = resp.getTransactionByHeader().get(headerDTO.getId());

            // Xu ly giao dich
            processBuildTransactions(context, headerDTO, cancelHeader, transactions, resp, result);
        }

        return result;
    }

    protected void processBuildTransactions(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvHeader cancelHeader,
            List<InvTransactionDTO> transactions,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        if (CollectionUtils.isEmpty(transactions)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        int count = 1;

        for (InvTransactionDTO transaction : transactions) {
            validateRow(context, count, headerDTO, transaction, resp);

            InvTransaction newInvTransaction =
                    InvTransaction.ofDocumentCancel(context, headerDTO, cancelHeader, transaction);

            result.getTransactions().add(newInvTransaction);

            // Build Tai khoan
            buildAccounting(context, transaction, newInvTransaction, resp, result);

            afterBuildTransaction(context, headerDTO, transaction, cancelHeader, newInvTransaction, resp, result);

            count++;
        }
    }

    protected abstract void afterBuildTransaction(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            InvHeader cancelHeader,
            InvTransaction newInvTransaction,
            BasicInfoResponse resp,
            DocumentResult result
    );

    protected void buildAccounting(
            RequestContext context,
            InvTransactionDTO transactionDTO,
            InvTransaction newTransaction,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        List<AccountResponse> accounts = resp.getAccountGroupMap().get(transactionDTO.getId());

        if (ObjectUtils.isEmpty(accounts)) {
            return;
        }

        for (AccountResponse account : accounts) {
            InvAccounting accounting = InvAccounting.ofDocumentCancel(context, account);
            accounting.setInvTransactionId(newTransaction.getId());
            result.getAccountings().add(accounting);
        }
    }

    private BasicInfoResponse buildBasicInfoResponse(
            RequestContext context,
            Set<String> codes,
            Set<String> transCodes,
            Collection<InvTransactionDTO> transactionDTOs,
            String action
    ) {
        return baseBuilddBasicInfoResponse(context, codes, transCodes, transactionDTOs, action);
    }

    private BasicInfoResponse buildBasicInfoResponse(
            RequestContext context,
            Collection<InvHeaderDTO> headerDTOs,
            Collection<InvTransactionDTO> transactionDTOs
    ) {
        Set<String> codes = new HashSet<>();
        Set<String> transCodes = new HashSet<>();

        headerDTOs.forEach(headerDTO -> {
            codes.add(headerDTO.getCode());
            transCodes.add(headerDTO.getTransCode());
        });

        return baseBuilddBasicInfoResponse(context, codes, transCodes, transactionDTOs, "cancel");
    }

    private BasicInfoResponse baseBuilddBasicInfoResponse(
            RequestContext context,
            Set<String> codes,
            Set<String> transCodes,
            Collection<InvTransactionDTO> transactionDTOs,
            String action
    ) {
        if (ObjectUtils.isEmpty(codes) || ObjectUtils.isEmpty(transCodes)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        if (!"repost".equalsIgnoreCase(action)) {
            boolean exists = invHeaderRepo.existsAllByCompanyIdAndRefCodeInAndStatusIn(
                    context.getCompanyId(), codes, ApplicationConstants.ALLOW_STATUS
            );
            if (exists) {
                throw new BusinessException(ValidationCode.inv_header_validate_exists_ref_code);
            }
        }

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();
        Set<String> refHeaderCodes = new HashSet<>();
        Set<Long> transactionIds = new HashSet<>();

        transactionDTOs.forEach(transaction -> {
            transactionIds.add(transaction.getId());
            Optional.ofNullable(transaction.getLotCode()).ifPresent(lotCodes::add);
            Optional.ofNullable(transaction.getItemCode()).ifPresent(itemCodes::add);
            Optional.ofNullable(transaction.getSiteCode()).ifPresent(siteCodes::add);
            Optional.ofNullable(transaction.getWarehouseCode()).ifPresent(warehouseCodes::add);
            Optional.ofNullable(transaction.getRefHeaderCode()).ifPresent(refHeaderCodes::add);
        });

        // Thong tin Lo
        Map<String, LotMasterDTO> lotMasterMap =
                lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(),
                        itemCodes, siteCodes, warehouseCodes,
                        -1
                ).collect(Collectors.toMap(LotMasterDTO::getCode, Function.identity()));

        // Thong tin Hang hoa
        Map<String, ItemDTO> itemMap = itemClient.getMapByCodes(context, itemCodes);

        // Thong tin giao dich
        Map<Long, List<InvTransactionDTO>> transactionByHeader =
                transactionDTOs.stream().collect(Collectors.groupingBy(InvTransactionDTO::getInvHeaderId));

        // Thong tin tai khoan
        Map<Long, List<AccountResponse>> accountGroupMap;
        try (Stream<AccountResponse> stream = getInvAccountingService()
                .getAccountByTransactionIds(context, transactionIds)) {
            accountGroupMap = stream.collect(Collectors.groupingBy(AccountResponse::getInvTransactionId));
        }

        // Thong tin giao dich Lo
        Map<Long, List<LotTransactionDTO>> lotTransactionGroupMap;
        try (Stream<LotTransactionDTO> stream = lotTransactionRepo
                .findTransactionByLotCodes(context.getCompanyId(), lotCodes)) {
            lotTransactionGroupMap = stream.collect(Collectors.groupingBy(LotTransactionDTO::getInvTransactionId));
        }

        // Thong tin ton kho
        Map<String, ItemWarehouseDTO> itemWarehouseMap = getItemWarehouseService()
                .getItemWarehouseDTOByMap(context, siteCodes, warehouseCodes, itemCodes);

        // Thong tin Hoa don
        Map<String, ApInvoiceTransactionDTO> apInvoiceTransactionMap =
                Optional.ofNullable(sharedInvoiceAPI.getApInvoiceTransactionByGR(context, refHeaderCodes))
                        .orElse(Collections.emptyList())
                        .stream()
                        .collect(Collectors.toMap(
                                m -> StringUtils.buildMultiKey(m.getGrHeaderCode(), m.getRefTransactionId()),
                                Function.identity(),
                                (a, b) -> a
                        ));

        return BasicInfoResponse.builder()
                .transactionByHeader(transactionByHeader)
                .accountGroupMap(accountGroupMap)
                .lotMasterMap(lotMasterMap)
                .itemMap(itemMap)
                .transactionTypeMap(getTransactionTypeMap(context, transCodes))
                .lotTransactionGroupMap(lotTransactionGroupMap)
                .itemWarehouseMap(itemWarehouseMap)
                .apInvoiceTransactionMap(apInvoiceTransactionMap)
                .itemCodes(itemCodes)
                .siteCodes(siteCodes)
                .warehouseCodes(warehouseCodes)
                .lotCodes(lotCodes)
                .build();
    }

    protected BasicInfoResponse buildBasicInfoResponse(
            RequestContext context,
            List<InvHeaderDTO> headerDTOs
    ) {
        Set<String> transCodes = new HashSet<>();
        Set<String> headerCodes = new HashSet<>();
        Map<Long, InvHeaderDTO> headerMap = new HashMap<>(headerDTOs.size());
        for (InvHeaderDTO headerDTO : headerDTOs) {
            headerCodes.add(headerDTO.getCode());
            transCodes.add(headerDTO.getTransCode());
            headerMap.put(headerDTO.getId(), headerDTO);
        }
        Set<Long> headerIds = headerMap.keySet();

        List<InvTransactionDTO> transactions = getInvTransactionService().getListDTOByHeaderIds(context, headerIds);

        Map<Long, List<InvTransactionDTO>> transactionGroupMap = new HashMap<>();
        Map<Long, List<LotTransactionDTO>> lotTransactionGroupHeaderMap = new HashMap<>();
        Set<String> lotCodes = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> refHeaderCodes = new HashSet<>();

        // boolean isCompany = configService.isCompany(context);

        for (InvTransactionDTO transaction : transactions) {
            Optional.ofNullable(transaction.getRefHeaderCode()).ifPresent(refHeaderCodes::add);

            // Group by header
            transactionGroupMap
                    .computeIfAbsent(transaction.getInvHeaderId(), k -> new ArrayList<>())
                    .add(transaction);

            List<LotTransactionDTO> lotTransactions = transaction.getLotTransactions();
            if (ObjectUtils.isNotEmpty(lotTransactions)) {
                lotTransactions.forEach(lotTransaction -> {
                    // Group by Key Site
                    lotTransactionGroupHeaderMap
                            .computeIfAbsent(lotTransaction.getInvHeaderId(), k -> new ArrayList<>())
                            .add(lotTransaction);
                    if (ObjectUtils.isNotEmpty(lotTransaction.getLotCode())) {
                        lotCodes.add(lotTransaction.getLotCode());
                    }
                });
            }

            // Collect ids
            if (ObjectUtils.isNotEmpty(transaction.getLotCode())) lotCodes.add(transaction.getLotCode());
            if (ObjectUtils.isNotEmpty(transaction.getItemCode())) itemCodes.add(transaction.getItemCode());
            if (ObjectUtils.isNotEmpty(transaction.getWarehouseCode()))
                warehouseCodes.add(transaction.getWarehouseCode());
            if (ObjectUtils.isNotEmpty(transaction.getSiteCode())) siteCodes.add(transaction.getSiteCode());
        }

        BasicInfoResponse resp = BasicInfoResponse.builder()
                .headerMap(headerMap)
                .transactionGroupMap(transactionGroupMap)
                .lotTransactionGroupHeaderMap(lotTransactionGroupHeaderMap)
                .itemMap(itemClient.getMapByCodes(context, itemCodes))
                .lotMasterMap(lotMasterRepo.getLotMasterDTOsBy(context.getCompanyId(), lotCodes, -1)
                        .collect(Collectors.toMap(LotMasterDTO::getCode, Function.identity())))
                .itemWarehouseMap(getItemWarehouseService()
                        .getItemWarehouseDTOByMap(context, siteCodes, warehouseCodes, itemCodes))
                .itemSiteMap(getItemSiteService()
                        .getItemSiteDTOByMap(context, siteCodes, itemCodes))
                .transactionTypeMap(getTransactionTypeMap(context, transCodes))
                .isCompany(configService.isCompany(context))
                .headerIds(headerIds)
                .headerCodes(headerCodes)
                .refHeaderCodes(refHeaderCodes)
                .siteCodes(siteCodes)
                .warehouseCodes(warehouseCodes)
                .itemCodes(itemCodes)
                .lotCodes(lotCodes)
                .build();

        log.info("---> CancelDocument.buildBasicInfoResponse() ---> type={} companyId={} " +
                        "headerCount={} transactionCount={} lotTransactionCount={} itemCount={} " +
                        "lotCount={} itemWarehouseCount={} itemSiteCount={}",
                getType(), context.getCompanyId(), headerMap.size(), transactions.size(),
                lotTransactionGroupHeaderMap.values().stream().mapToInt(List::size).sum(),
                resp.getItemMap().size(), resp.getLotMasterMap().size(),
                resp.getItemWarehouseMap().size(), resp.getItemSiteMap().size());

        if (resp.getItemWarehouseMap().isEmpty() && !transactions.isEmpty()) {
            log.warn("---> CancelDocument.buildBasicInfoResponse() ---> No active item warehouse loaded | " +
                            "type={} companyId={} headerIds={} itemCodes={} siteCodes={} warehouseCodes={}",
                    getType(), context.getCompanyId(), headerIds, itemCodes, siteCodes, warehouseCodes);
        }

        // Load them thong tin can thiet
        buildBasicInfoResponse(context, resp);

        return resp;
    }

    protected abstract void buildBasicInfoResponse(
            RequestContext context,
            BasicInfoResponse resp
    );

    protected <T extends BaseTransactionDTO> void updateLotBase(
            RequestContext context,
            InvHeaderDTO headerDTO,
            T transaction,
            BigDecimal quantity,
            BasicInfoResponse resp,
            DocumentResult result,
            ApplicationConstants.Command command
    ) {
        LotMasterDTO lotMasterDTO = resp.getLotMasterMap().get(transaction.getLotCode());

        if (ObjectUtils.isEmpty(lotMasterDTO)) {
            throw new BusinessException(ValidationCode.lot_not_found);
        }

        BigDecimal newAvailable = applyMovement(lotMasterDTO.getAvailable(), quantity);

        if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity);
        }

        LotMasterDTO oldLotMasterDTO = MapperUtils.copy(lotMasterDTO, new LotMasterDTO());

        lotMasterDTO.setAvailable(newAvailable);

        // Cap nhap trang thai
        lotMasterDTO.setStatus(lotMasterDTO.getAvailable().compareTo(BigDecimal.ZERO) > 0 ? ApplicationConstants.STATUS_ACTIVE : ApplicationConstants.STATUS_INACTIVE);
        lotMasterDTO.setUpdateBy(context.getRequester());

        resp.getLotMasterMap().put(transaction.getLotCode(), lotMasterDTO);

        result.getLotHistories().add(
                LotHistoryDTO.buildHistory(
                        lotMasterDTO, oldLotMasterDTO, headerDTO,
                        transaction, quantity, command.name()
                )
        );

    }

    protected <T extends BaseTransactionDTO> ItemWarehouseDTO updateItemWarehouseBase(
            RequestContext context,
            T transaction,
            BigDecimal qty,
            BasicInfoResponse resp
    ) {
        String key = buildKeyItemWarehouse(transaction);

        ItemWarehouseDTO itemWarehouseDTO = resp.getItemWarehouseMap().get(key);

        if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
            logMissingItemWarehouse(context, transaction, resp, key, "update-stock");
            throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
        }

        logItemWarehouseLookup(context, transaction, itemWarehouseDTO, key, "update-stock");

        BigDecimal newAvailable = applyMovement(itemWarehouseDTO.getAvailable(), qty);

        if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
        }

        ItemWarehouseDTO oldItemWarehouseDTO = MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());

        itemWarehouseDTO.setAvailable(newAvailable);
        itemWarehouseDTO.setOnHand(applyMovement(itemWarehouseDTO.getOnHand(), qty));

        itemWarehouseDTO.setUpdateBy(context.getRequester());

        // Gan lai du lieu
        resp.getItemWarehouseMap().put(key, itemWarehouseDTO);

        return oldItemWarehouseDTO;
    }

    protected <T extends BaseTransactionDTO> void logItemWarehouseLookup(
            RequestContext context,
            T transaction,
            ItemWarehouseDTO itemWarehouse,
            String lookupKey,
            String phase
    ) {
        log.info("---> CancelDocument.itemWarehouseLookup() ---> phase={} type={} companyId={} " +
                        "transactionId={} headerId={} itemId={} unitBase={} siteId={} warehouseId={} " +
                        "locationId={} lookupKey={} itemWarehouseId={} available={} onHand={}",
                phase, getType(), context.getCompanyId(), transaction.getId(), transaction.getHeaderId(),
                transaction.getItemId(), transaction.getUnitBase(), transaction.getSiteId(),
                transaction.getWarehouseId(), transaction.getLocationId(), lookupKey,
                itemWarehouse.getId(), itemWarehouse.getAvailable(), itemWarehouse.getOnHand());
    }

    /**
     * Log the complete inventory identity only on a failed lookup. This is kept in
     * one place so GR and GI cancellation failures can be compared consistently
     * in production without logging the whole inventory map.
     * /
    protected <T extends BaseTransactionDTO> void logMissingItemWarehouse(
            RequestContext context,
            T transaction,
            BasicInfoResponse resp,
            String lookupKey,
            String phase
    ) {
        Map<String, ItemWarehouseDTO> itemWarehouseMap = Optional
                .ofNullable(resp.getItemWarehouseMap())
                .orElse(Collections.emptyMap());

        List<String> candidates = itemWarehouseMap.values().stream()
                .filter(Objects::nonNull)
                .filter(iw -> Objects.equals(iw.getItemId(), transaction.getItemId()))
                .filter(iw -> Objects.equals(iw.getSiteId(), transaction.getSiteId()))
                .filter(iw -> Objects.equals(iw.getWarehouseId(), transaction.getWarehouseId()))
                .limit(10)
                .map(iw -> StringUtils.buildKey(
                        iw.getUnit(), iw.getItemId(), iw.getSiteId(),
                        iw.getWarehouseId(), iw.getLocationId()))
                .toList();

        log.warn("---> CancelDocument.itemWarehouseNotFound() ---> " +
                        "phase={} companyId={} transactionType={} transactionId={} headerId={} headerCode={} " +
                        "itemId={} itemCode={} unit={} unitBase={} siteId={} siteCode={} " +
                        "warehouseId={} warehouseCode={} locationId={} locationCode={} " +
                        "lookupKey={} loadedInventoryCount={} candidateKeys={}",
                phase, context.getCompanyId(), getType(), transaction.getId(),
                transaction.getHeaderId(), transaction.getHeaderCode(),
                transaction.getItemId(), transaction.getItemCode(), transaction.getUnit(), transaction.getUnitBase(),
                transaction.getSiteId(), transaction.getSiteCode(),
                transaction.getWarehouseId(), transaction.getWarehouseCode(),
                transaction.getLocationId(), transaction.getLocationCode(),
                lookupKey, itemWarehouseMap.size(), candidates);
    }

    protected BigDecimal applyMovement(
            BigDecimal current,
            BigDecimal qty
    ) {
        return isIncrease() ? current.add(qty) : current.subtract(qty);
    }

    protected BigDecimal convertToBase(
            RequestContext context,
            InvTransactionDTO transaction,
            ItemDTO itemDTO
    ) {
        String currentBaseUnit = itemDTO.getUnit();
        if (ObjectUtils.isEmpty(currentBaseUnit)) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
        }
        return resolveHistoricalBaseQuantity(context, transaction, currentBaseUnit);
    }

    protected BigDecimal getBaseQuantity(
            RequestContext context,
            BasicInfoResponse resp,
            InvTransactionDTO tx
    ) {
        ItemDTO itemDTO = resp.getItemMap().get(tx.getItemCode());

        if (ObjectUtils.isEmpty(itemDTO)) {
            throw new BusinessException(ValidationCode.item_validate_not_found);
        }

        String currentBaseUnit = itemDTO.getUnit();
        if (ObjectUtils.isEmpty(currentBaseUnit)) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
        }
        return resolveHistoricalBaseQuantity(context, tx, currentBaseUnit);
    }

    /**
     * Uu tien snapshot cua giao dich goc. Chi du lieu legacy thieu snapshot moi
     * duoc phep quy doi lai theo cau hinh hien tai.
     * /
    protected BigDecimal resolveHistoricalBaseQuantity(
            RequestContext context,
            InvTransactionDTO transaction,
            String currentBaseUnit
    ) {
        if (transaction.getQuantity() == null
                || transaction.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ValidationCode.transaction_validate_quantity_not_positive);
        }
        if (transaction.getBaseQuantity() != null) {
            if (transaction.getBaseQuantity().compareTo(BigDecimal.ZERO) <= 0
                    || ObjectUtils.isEmpty(transaction.getUnitBase())) {
                throw new BusinessException(ValidationCode.transaction_validate_not_blank_base_quantity);
            }
            validateLotMovementSnapshot(transaction, transaction.getBaseQuantity());
            return transaction.getBaseQuantity();
        }

        String storedBaseUnit = ObjectUtils.isNotEmpty(transaction.getUnitBase())
                ? transaction.getUnitBase() : currentBaseUnit;
        transaction.setUnitBase(storedBaseUnit);
        if (Objects.equals(storedBaseUnit, transaction.getUnit())) {
            transaction.setBaseQuantity(transaction.getQuantity());
            return transaction.getQuantity();
        }

        BigDecimal converted = getItemExchangeService().convertQuantity(
                context,
                transaction.getItemCode(),
                transaction.getUnit(),
                storedBaseUnit,
                transaction.getQuantity());
        validateLotMovementSnapshot(transaction, converted);
        transaction.setBaseQuantity(converted);
        log.warn("Cancel legacy transaction missing base snapshot; recalculated with current exchange: "
                        + "companyId={}, transactionId={}, itemCode={}, quantity={}, unit={}, baseQuantity={}, baseUnit={}",
                context.getCompanyId(), transaction.getId(), transaction.getItemCode(),
                transaction.getQuantity(), transaction.getUnit(), converted, storedBaseUnit);
        return converted;
    }

    private void validateLotMovementSnapshot(
            InvTransactionDTO transaction,
            BigDecimal baseQuantity
    ) {
        List<LotTransactionDTO> movements = Optional.ofNullable(
                transaction.getLotTransactions()).orElse(List.of());
        if (movements.isEmpty()) {
            return;
        }
        BigDecimal movementQuantity = movements.stream()
                .map(LotTransactionDTO::getQuantity)
                .filter(Objects::nonNull)
                .map(BigDecimal::abs)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (movementQuantity.compareTo(BigDecimal.ZERO) > 0
                && movementQuantity.compareTo(baseQuantity.abs()) != 0) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_cancel_snapshot_mismatch,
                    transaction.getId(), transaction.getRefId());
        }
    }

    protected Map<String, TransactionTypeDTO> getTransactionTypeMap(
            RequestContext context, Set<String> transCodes
    ) {
        return supportService.getTransactionTypeMap(context, transCodes);
    }

    protected void saveAll(RequestContext context, DocumentResult result) {
        if (ObjectUtils.isEmpty(result)) {
            throw new BusinessException(ValidationCode.not_found_data_save);
        }

        accountUsageValidator.validateEntities(
                context, result.getAccountings(), "CancelDocument.create");

        invHeaderRepo.saveAll(result.getHeaders());
        invTransactionRepo.saveAll(result.getTransactions());

        if (ObjectUtils.isNotEmpty(result.getAccountings())) {
            invAccountingRepo.saveAll(result.getAccountings());
        }

        if (ObjectUtils.isNotEmpty(result.getLotTransactions())) {
            lotTransactionRepo.saveAll(result.getLotTransactions());
        }
    }

    protected void saveBatchAll(
            RequestContext context,
            Set<Long> headerIds,
            List<InvHeaderDTO> headers,
            DocumentResult result
    ) {
        boolean success = true;
        DataSource dataSource = null;
        Connection connection = null;
        try {
            log.info("---> CancelDocument.saveBatchAll() ---> Start | type={} companyId={} headerIds={} " +
                            "itemSites={} itemSiteHistories={} itemWarehouses={} itemWarehouseHistories={} " +
                            "lots={} lotHistories={}",
                    getType(), context.getCompanyId(), headerIds,
                    result.getItemSites().size(), result.getItemSiteHistories().size(),
                    result.getItemWarehouses().size(), result.getItemWarehouseHistories().size(),
                    result.getLotMasters().size(), result.getLotHistories().size());

            dataSource = getDataSource(context);
            if (dataSource == null) {
                log.error("---> CancelDocument.saveBatchAll() ---> Tenant datasource not found | " +
                                "type={} companyId={} headerIds={}",
                        getType(), context.getCompanyId(), headerIds);
            }
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            // Luu Hang hoa theo Nha may
            itemSiteCustomRepo.processSaveAll(connection, context, result.getItemSites());

            // Luu lich su Hang hoa theo Nha may
            itemSiteHistoryCustomRepo.processSaveAll(connection, context, result.getItemSiteHistories());

            // Luu Ton kho
            itemWarehouseCustomRepo.processSaveAll(connection, context, result.getItemWarehouses());

            // Luu lich su Ton kho
            itemWarehouseHistoryCustomRepo.processSaveAll(connection, context, result.getItemWarehouseHistories());

            // Luu Lo
            lotMasterCustomRepo.processSaveAll(connection, context, result.getLotMasters());

            // Luu lich su Lo
            lotHistoryCustomRepo.processSaveAll(connection, context, result.getLotHistories());

            // Xu ly cap nhap trang thai, danh dau da huy
            getInvHeaderService().cancelDocuments(context, headerIds, ApplicationConstants.STATUS_APPROVED);

            // Luu khac
            saveBatchOtherAll(context, headerIds, headers, result);

            connection.commit();
            log.info("---> CancelDocument.saveBatchAll() ---> Commit success | type={} companyId={} headerIds={}",
                    getType(), context.getCompanyId(), headerIds);
        } catch (Exception e) {
            success = false;
            log.error("---> CancelDocument.saveBatchAll() ---> Error before completion | type={} companyId={} " +
                            "headerIds={} connectionCreated={} message={}",
                    getType(), context.getCompanyId(), headerIds, connection != null, e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);

            if (success) {
                // Dong bo du lieu sang ERP-GL
                headers.forEach(header -> {
                    log.info("---> CancelDocument.syncCancelErpGL() ---> Start | type={} companyId={} " +
                                    "headerId={} headerCode={}",
                            getType(), context.getCompanyId(), header.getId(), header.getCode());
                    integrationService.syncCancelErpGL(context, header);
                    log.info("---> CancelDocument.syncCancelErpGL() ---> Success | type={} companyId={} " +
                                    "headerId={} headerCode={}",
                            getType(), context.getCompanyId(), header.getId(), header.getCode());
                });
            }
        }
    }

    public abstract void saveBatchOtherAll(
            RequestContext context,
            Set<Long> headerIds,
            List<InvHeaderDTO> headers,
            DocumentResult result
    );

    public static String buildKeyItemSite(
            boolean isCompany,
            ItemSiteHistoryDTO dto
    ) {
        // Khóa xử lý tồn kho dùng ID; code chỉ dùng tại biên API.
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public static String buildKeyItemSite(
            boolean isCompany,
            ItemWarehouseDTO dto
    ) {
        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public static <T extends BaseTransactionDTO> String buildKeyItemSite(
            boolean isCompany,
            T dto
    ) {
        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnitBase(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnitBase(), dto.getItemId(), dto.getSiteId());
    }

    public static <T extends BaseTransactionDTO> String buildKeyItemWarehouse(T dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId()
        );
    }

    public static String buildKeyItemWarehouse(ItemWarehouseDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId()
        );
    }

    /**
     * Validate giao dịch không được có hóa đơn AP đã liên kết.
     * Dùng chung cho GRDocumentHandler (hủy phiếu nhập) và GIDocumentHandler (hủy phiếu GI_RET).
     * Key tra cứu: refHeaderCode + refId (ID giao dịch gốc bên GR).
     * /
    protected void validateTransactionInvoice(
            int count,
            InvTransactionDTO invTransactionDTO,
            BasicInfoResponse resp
    ) {
        String refKey = StringUtils.buildMultiKey(
                invTransactionDTO.getRefHeaderCode(),
                invTransactionDTO.getRefId()
        );

        ApInvoiceTransactionDTO apInvoice = resp.getApInvoiceTransactionMap().get(refKey);
        if (ObjectUtils.isNotEmpty(apInvoice)) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_has_invoice_ap,
                    count, refKey
            );
        }
    }

}

 */
