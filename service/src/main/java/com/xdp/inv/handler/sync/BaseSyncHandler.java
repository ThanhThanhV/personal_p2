package com.xdp.inv.handler.sync;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.InvAccountingCustomRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.request.service.WmsRequestService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;

@Slf4j
@RequiredArgsConstructor
public abstract class BaseSyncHandler implements SyncHandler {

    @Autowired
    protected InvHeaderRepo invHeaderRepo;

    @Autowired
    protected InvHeaderCustomRepo invHeaderCustomRepo;

    @Autowired
    protected InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    protected InvAccountingCustomRepo invAccountingCustomRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ConfigService configService;

    @Autowired
    protected MdInventoryCatalog mdCatalog;



    @Autowired
    protected InvAccountingService invAccountingService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected MdItemExchangeService mdItemExchangeService;

    // @Autowired
    // protected LogSyncDataService logSyncDataService;

    @Autowired
    protected IntegrationService integrationService;

    @Autowired
    protected ExecuteErpMdService executeErpMdService;

    @Autowired
    protected AccountUsageValidator accountUsageValidator;

    @Autowired
    protected SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    protected CoElementService coElementService;

    @Autowired
    protected WmsEnrichmentService wmsEnrichmentService;

    @Autowired
    protected WmsRequestService wmsRequestService;

    private DataSource springDataSource;

    @Autowired
    public void setSpringDataSource(DataSource springDataSource) {
        this.springDataSource = springDataSource;
    }

    protected CalculationHandlerFactory getCalculationHandlerFactory() {
        return StaticContextAccessor.getBean(CalculationHandlerFactory.class);
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            // Dung DataSource Spring inject de batch nhap tham gia cung transaction
            // va khoa GR-PO; khong lay target DataSource tao connection rieng.
            return springDataSource;
        } catch (TenantNotFoundException e) {
            BusinessException failure = new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(e);
            throw failure;
        }
    }

    protected void syncErpGL(RequestContext context, InvHeaderDTO invHeaderDTO, List<InvAccountingDTO> invAccountingDTOs, List<CoElement> elements) {
        afterCommit(() -> {
            try {
                integrationService.syncErpGL(context, invHeaderDTO, invAccountingDTOs, elements);
            } catch (Exception e) {
                log.error("---> BaseSyncHandler.syncErpGL() ---> Error syncing ERP GL: {}", e.getMessage(), e);
            }
        });
    }

    protected void syncErpGL(
            RequestContext context, InvHeaderDTO invHeaderDTO,
            List<InvAccountingDTO> invAccountingDTOs, List<CoElement> elements,
            Set<String> postableAccountCodes
    ) {
        afterCommit(() -> integrationService.syncErpGL(
                context, invHeaderDTO, invAccountingDTOs, elements, postableAccountCodes));
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
        } else action.run();
    }

    protected void copyHeader(RequestContext context, InvHeaderDTO header, boolean isKeepCode) {
        String uid = header.getCreateBy();
        if (ObjectUtils.isNotEmpty(uid)) {
            context.setRequester(uid);
        }

        header.setId(SnowflakeId.getInstance().nextId());
        header.setCode(isKeepCode ? header.getCode() : generateCode(context, header));
        header.setDocumentNo(generateDocumentNo(context, header.getTransDate(), header.getTransaction()));
        header.setCurrency(Optional.ofNullable(header.getCurrency()).orElse("VND"));
        header.setExchangeRate(Objects.equals(header.getCurrency(), "VND") ? BigDecimal.ONE : header.getExchangeRate());
        header.setNew(true);
        header.setVersion(0L);
        header.setApplication(getApplication(header.getTransType()));
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(uid);
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(uid);
        header.setStatus(header.getSyncAuto() ? ApplicationConstants.STATUS_APPROVED : ApplicationConstants.STATUS_NEW);
        log.info("---> BaseSyncHandler.copyHeader() → id={} code={} docNo={} status={} application={}",
                header.getId(), header.getCode(), header.getDocumentNo(), header.getStatus(), header.getApplication());
    }

    protected void copyTransaction(RequestContext context, InvHeaderDTO header, InvTransactionDTO transaction, String refHeaderCode, boolean keepRef) {
        if (ApplicationConstants.AdjustmentType.fromCode(header.getTransaction()).isPresent()) {
            // ADJ su dung LotMaster thuc te, khong mang snapshot catalog cua GR.
            transaction.setUseManualLot(false);
            transaction.setSelectedLotCatalogId(null);
            transaction.setSelectedLotCatalogCode(null);
        }
        if (!keepRef) {
            transaction.setRefId(transaction.getId());
            transaction.setRefCode(transaction.getCode());
        }

        transaction.setRefHeaderCode(Optional.ofNullable(refHeaderCode).orElse(header.getCode()));
        transaction.setId(SnowflakeId.getInstance().nextId());
        transaction.setCode(null);
        transaction.setInvHeaderId(header.getId());
        transaction.setTransDate(header.getTransDate());

        transaction.setCreateDate(context.getRequestTime());
        transaction.setCreateBy(header.getCreateBy());
        transaction.setModifiedDate(context.getRequestTime());
        transaction.setUpdateBy(header.getUpdateBy());
        transaction.setNew(true);
        transaction.setVersion(0L);

        BigDecimal quantity = Optional.ofNullable(transaction.getQuantity())
                .orElse(BigDecimal.ZERO);

        BigDecimal unitCost = Optional.ofNullable(transaction.getUnitCost())
                .orElse(BigDecimal.ZERO);

        transaction.setTotalAmount(quantity.multiply(unitCost));
    }

    protected Map<Long, ItemDTO> validateTransactionIds(RequestContext context, List<InvTransactionDTO> transactions) {
        return validateTransactionIds(context, transactions, null);
    }

    protected Map<Long, ItemDTO> validateTransactionIds(
            RequestContext context, List<InvTransactionDTO> transactions, String headerCode
    ) {
        ValidateUtils.ItemStorageDuplicates duplicates = new ValidateUtils.ItemStorageDuplicates();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        for (InvTransactionDTO transaction : transactions) {
            validateAndNormalizeUnit(transaction);
            if (transaction.getItemId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_transaction_validate_not_blank_item_id);
            }
            if (transaction.getSiteId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_transaction_validate_not_blank_site_id);
            }
            if (transaction.getWarehouseId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_transaction_validate_not_blank_warehouse_id);
            }
            itemIds.add(transaction.getItemId());
            siteIds.add(transaction.getSiteId());
            warehouseIds.add(transaction.getWarehouseId());
        }

        Map<Long, SiteDTO> sites = mdCatalog.sitesByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouses = mdCatalog.warehousesByIds(context, warehouseIds);
        Map<Long, ItemDTO> items = mdCatalog.itemsWithExchangesByIds(context, itemIds);

        for (InvTransactionDTO transaction : transactions) {
            ItemDTO item = items.get(transaction.getItemId());
            if (item == null || item.getUnit() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }
            ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(item);
            if (itemError != null) {
                throw new BusinessException(itemError, item.getCode());
            }
            String itemBaseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
            if (transaction.getUnitBase() != null
                    && !Objects.equals(transaction.getUnitBase(), itemBaseUnit)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.transaction_validate_sync_base_unit_mismatch);
            }

            BigDecimal calculatedBaseQuantity = mdItemExchangeService.convertQuantity(
                    item.getId(), transaction.getUnit(), itemBaseUnit,
                    transaction.getQuantity(), item);
            if (transaction.getBaseQuantity() != null
                    && transaction.getBaseQuantity().compareTo(calculatedBaseQuantity) != 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.transaction_validate_sync_base_quantity_mismatch);
            }

            // Chi ghi snapshot sau khi du lieu nguon da duoc doi chieu thanh cong.
            transaction.setUnitBase(itemBaseUnit);
            transaction.setBaseQuantity(calculatedBaseQuantity);
            SiteDTO site = sites.get(transaction.getSiteId());
            if (site == null || !Objects.equals(site.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.site_validate_not_found_id);
            }
            WarehouseDTO warehouse = warehouses.get(transaction.getWarehouseId());
            if (warehouse == null || !Objects.equals(warehouse.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_validate_not_found_id);
            }
            if (!Objects.equals(warehouse.getSiteId(), transaction.getSiteId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
            }

            // Always enrich codes from the validated master data. Incoming codes may be
            // missing or stale, while the IDs are the authoritative references.
            transaction.setSiteCode(site.getCode());
            transaction.setWarehouseCode(warehouse.getCode());
            transaction.setItemCode(item.getCode());
            // Chặn trong vòng đối soát ID hiện hữu, trước build lô, tính tồn và đồng bộ kế toán.
            if (!Boolean.TRUE.equals(transaction.getIsDiscountItem()) && !duplicates.add(transaction)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_duplicate_item_storage,
                        ValidateUtils.ItemStorageDuplicates.messageArgs(headerCode, transaction));
            }
        }
        return items;
    }

    /**
     * Chuan hoa va validate unit cua mot dong sync ngay trong vong lap xu ly hien co.
     */
    protected void validateAndNormalizeUnit(InvTransactionDTO transaction) {
        if (transaction == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        if (ObjectUtils.isEmpty(transaction.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_blank_unit);
        }
        transaction.setUnit(CodeValidator.validateAndNormalizeUnit(transaction.getUnit()));
        if (transaction.getUnitBase() != null) {
            transaction.setUnitBase(
                    CodeValidator.validateAndNormalizeUnit(transaction.getUnitBase())
            );
        }
    }

    private String getApplication(String transType) {
        String application = ApplicationConstants.Application.scm_po_service.getValue();
        if (Set.of(
                TransactionType.GI_SO.getValue(),
                TransactionType.SR.getValue(),
                TransactionType.SI.getValue()
        ).contains(transType)) {
            application = ApplicationConstants.Application.scm_so_service.getValue();
        }

        if (Set.of(
                TransactionType.GR_PO.getValue(),
                TransactionType.GI_RET.getValue()
        ).contains(transType)) {
            application = ApplicationConstants.Application.scm_po_service.getValue();
        }

        return application;
    }

    private String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                null,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType()),
                dto.getTransDate()
        );
    }

    private String generateDocumentNo(RequestContext context, Instant transDate, String transaction) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                "document_no",
                Map.of(ApplicationConstants.GenCodeType.INV.getValue(), Optional.ofNullable(transaction).orElse(ApplicationConstants.GenCodeType.INV.getValue())),
                transDate
        );
    }

    protected Map<String, Object> handleProcess(
            RequestContext context,
            boolean syncAuto,
            TransactionType transactionType,
            HeaderRequest request
    ) {
        // 1. Enrich code fields in DTOs before hạch toán to save correct codes to core tables
        try {
            if (wmsEnrichmentService != null) {
                if (request.getInvTransactions() != null) {
                    wmsEnrichmentService.enrichTransactionDTOs(context, request.getInvTransactions());
                }
                if (request.getLotTransactions() != null) {
                    wmsEnrichmentService.enrichLotTransactionDTOs(context, request.getLotTransactions());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to enrich DTO codes in sync pipeline: {}", e.getMessage());
        }

        Map<String, Object> result = new HashMap<>();
        result.put("status", "success");

        if (syncAuto) {
            result = getCalculationHandlerFactory()
                    .calculateSync(context, transactionType.getValue(), request, false);
        } else {
            saveBatchAll(context, request);
        }

        // 2. Trigger WMS planning / operations generation if sync succeeded
        if ("success".equals(result.get("status")) || !result.containsKey("status")) {
            try {
                if (wmsRequestService != null) {
                    wmsRequestService.processWmsSync(context, request.getHeader(), request.getInvTransactions());
                }
            } catch (Exception e) {
                log.error("Failed to process WMS sync records: {}", e.getMessage(), e);
            }
        }

        return result;
    }

    protected void saveBatchAll(RequestContext context, HeaderRequest request) {
        log.info("---> BaseSyncHandler.saveBatchAll() → invHeader={} txCount={} accountingCount={} lotTxCount={} itemWarehouseCount={}",
                request.getHeader().getCode(),
                request.getInvTransactions() != null ? request.getInvTransactions().size() : 0,
                request.getInvAccountings() != null ? request.getInvAccountings().size() : 0,
                request.getLotTransactions() != null ? request.getLotTransactions().size() : 0,
                request.getItemWarehouses() != null ? request.getItemWarehouses().size() : 0);
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
            }

            // Luu du lieu Giao dich
            log.info("---> BaseSyncHandler.saveBatchAll() → [1] save {} inv_transactions", request.getInvTransactions().size());
            invTransactionCustomRepo.processSaveAll(connection, context, request.getInvTransactions());

            // Luu du lieu Tai khoan
            log.info("---> BaseSyncHandler.saveBatchAll() → [2] save {} inv_accountings", request.getInvAccountings().size());
            invAccountingCustomRepo.processSaveAll(connection, context, request.getInvAccountings());

            // Luu du lieu khac
            saveBatchOtherAll(connection, context, request);

            // Tổng tiền lấy sau batch chi tiết; không INSERT rồi UPDATE header lần nữa.
            invHeaderCustomRepo.processSaveWithTotals(connection, context, request.getHeader());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

    }

    protected void saveBatchOtherAll(Connection connection, RequestContext context, HeaderRequest request) {
        log.info("---> BaseSyncHandler.saveBatchOtherAll() ---> Init...");
    }

}
