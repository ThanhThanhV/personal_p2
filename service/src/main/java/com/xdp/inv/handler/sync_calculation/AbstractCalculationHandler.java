package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.handler.ref_usage.RefUsageProcessor;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_so.sdk.api.SharedRefUsageSoAPI;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// isSourceOther = true, la luong day tu cac he thong khac ve tu dong tao cac du lieu tinh toan luon
// isSourceOther = false, la cac giao dich nhap tay tren he thong, nhung chua phe duyet, phe duyet thi se lay du lieu de tinh toan
@Slf4j
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AbstractCalculationHandler {

    public static final ThreadLocal<Boolean> SKIP_GL_SYNC = ThreadLocal.withInitial(() -> false);

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    Set<Integer> checkApprovedStatuses = Set.of(
            ApplicationConstants.STATUS_REJECTED,
            ApplicationConstants.STATUS_CANCELLED,
            ApplicationConstants.STATUS_APPROVED
    );

    /*Set<Integer> checkCancelStatuses = Set.of(
            ApplicationConstants.STATUS_NEW,
            ApplicationConstants.STATUS_PENDING
    );*/

    @Autowired
    protected InvTransactionRepo invTransactionRepo;

    @Autowired
    protected MdInventoryCatalog mdCatalog;

    @Autowired
    protected ItemSiteCustomRepo itemSiteCustomRepo;

    @Autowired
    protected ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;

    @Autowired
    protected LotTransactionRepo lotTransactionRepo;

    @Autowired
    protected LotTransactionCustomRepo lotTransactionCustomRepo;

    @Autowired
    protected InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    protected InvAccountingCustomRepo invAccountingCustomRepo;

    @Autowired
    protected LotMasterCustomRepo lotMasterCustomRepo;

    @Autowired
    protected LotBindingCustomRepo lotBindingCustomRepo;

    @Autowired
    protected ManualLotReceiptCustomRepo manualLotReceiptCustomRepo;

    @Autowired
    protected LotHistoryCustomRepo lotHistoryCustomRepo;

    @Autowired
    protected LotService lotService;

    @Autowired
    protected ItemSiteService itemSiteService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected MdItemExchangeService mdItemExchangeService;

    @Autowired
    protected PoReceivingBalanceService poReceivingBalanceService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ConfigService configService;

    @Autowired
    protected TenantManager tenantManager;

    /*@Autowired
    protected ApplicationEventPublisher eventPublisher;*/

    @Autowired
    protected IntegrationService integrationService;

    // Spring primary/routing DataSource — cùng instance mà JpaTransactionManager dùng
    @Autowired
    private DataSource springDataSource;

    // ================== COMMON UTILS ==================

    /**
     * Chuan hoa unit truoc khi cac calculation handler tao key hoac quy doi so luong.
     * Ho tro ca hai che do hien tai: throw hoac tra map validation error.
     */
    protected Map<String, Object> validateAndNormalizeCalculationUnit(
            BaseTransactionDTO transaction,
            Map<String, Object> validate,
            boolean isThrow
    ) {
        if (transaction == null) {
            return validate;
        }

        ApplicationConstants.ValidationCode unitError = unitValidationCode(transaction.getUnit());
        if (unitError != null) {
            return ValidateUtils.handleError(validate, unitError, isThrow);
        }
        transaction.setUnit(CodeValidator.normalizeUnit(transaction.getUnit()));

        if (transaction.getUnitBase() != null) {
            ApplicationConstants.ValidationCode unitBaseError =
                    unitValidationCode(transaction.getUnitBase());
            if (unitBaseError != null) {
                return ValidateUtils.handleError(validate, unitBaseError, isThrow);
            }
            transaction.setUnitBase(CodeValidator.normalizeUnit(transaction.getUnitBase()));
        }

        return validate;
    }

    /**
     * Lay so luong co so cho luc ghi so. Snapshot chi duoc dung khi co du ca
     * baseQuantity va unitBase; du lieu cu thieu mot trong hai truong se quy doi
     * lai theo don vi goc hien tai cua Item.
     */
    protected BigDecimal resolveBaseQuantity(
            RequestContext context,
            BaseTransactionDTO transaction,
            ItemDTO item,
            boolean preferStoredSnapshot
    ) {
        boolean hasCompleteSnapshot = preferStoredSnapshot
                && transaction.getBaseQuantity() != null
                && ObjectUtils.isNotEmpty(transaction.getUnitBase());

        if (hasCompleteSnapshot) {
            if (transaction.getBaseQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity);
            }
            return transaction.getBaseQuantity();
        }

        if (item == null || ObjectUtils.isEmpty(item.getUnit())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_validate_not_found_unit_base);
        }

        String normalizedBaseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        BigDecimal baseQuantity = mdItemExchangeService.convertQuantity(
                transaction.getItemId(),
                transaction.getUnit(),
                normalizedBaseUnit,
                transaction.getQuantity(),
                item
        );
        if (baseQuantity == null || baseQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity);
        }

        transaction.setUnitBase(normalizedBaseUnit);
        transaction.setBaseQuantity(baseQuantity);
        return baseQuantity;
    }

    private ApplicationConstants.ValidationCode unitValidationCode(String unit) {
        if (CodeValidator.checkValidateUnit(unit) == null) {
            return null;
        }
        String normalized = CodeValidator.normalizeUnit(unit);
        return normalized == null || normalized.isEmpty()
                ? ApplicationConstants.ValidationCode.not_blank_unit
                : ApplicationConstants.ValidationCode.invalid_unit_format;
    }

    protected String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return supportService.generateCode(
                    context,
                    ApplicationConstants.EntityType.lot,
                    null,
                    request
            );
            // return codeGeneratorService.generateCode(context, "Lot", null, request);
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return springDataSource;
        } catch (TenantNotFoundException e) {
            BusinessException failure = new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(e);
            throw failure;
        }
    }

    protected <T, R> void processRefUsage(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<T> DTOs,
            ApplicationConstants.Application application,
            Predicate<T> filter,
            Function<T, R> mapper,
            RefUsageProcessor<R> processor,
            boolean isReturn
    ) {
        if (!Objects.equals(headerDTO.getApplication(), application.getValue())) {
            log.debug("---> Skip processRefUsage, application={}", headerDTO.getApplication());
            return;
        }

        List<R> refUsages = DTOs.stream()
                .filter(filter)
                .map(mapper)
                .toList();

        if (ObjectUtils.isEmpty(refUsages)) {
            log.debug("Not found refUsages");
            return;
        }

        if (isReturn) {
            processor.cancel(context, refUsages);
        } else {
            processor.save(context, refUsages);
        }
    }

    protected boolean validRefUsage(InvTransactionDTO dto) {
        return ObjectUtils.isNotEmpty(dto.getRefHeaderCode())
                && ObjectUtils.isNotEmpty(dto.getRefId())
                && ObjectUtils.isNotEmpty(dto.getItemId())
                && ObjectUtils.isNotEmpty(dto.getQuantity());
    }

    protected void saveBatchAll(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSourceOther
    ) {
        saveBatchAll(context, invHeaderDTO, rs, isSourceOther, true);
    }

    protected List<InvTransactionDTO> loadPostingTransactions(RequestContext context, InvHeaderDTO header) {
        if (!header.isNew()) {
            try (Stream<InvTransactionDTO> rows = mdCatalog.readStockTransactions(context, invTransactionRepo.findStockCandidatesByHeaderId(context.getCompanyId(), header.getId()), true).stream()) {
                return rows.toList();
            }
        }
        try (Stream<InvTransactionDTO> rows = mdCatalog.readStockTransactions(context, invTransactionRepo.findWithUnwrittenHeaders(context.getCompanyId(), Set.of(header.getId())), true).stream()) {
            return rows.peek(row -> InvTransactionService.applyHeaderSnapshot(row, header)).toList();
        }
    }

    protected void saveBatchAll(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSourceOther,
            boolean syncGL
    ) {
        log.info("---> [SAVE] payload: itemSites={} itemSiteHistories={} itemWhHistories={} lots={} lotHistories={}",
                rs.getItemSites() != null ? rs.getItemSites().size() : 0,
                rs.getItemSiteHistories() != null ? rs.getItemSiteHistories().size() : 0,
                rs.getItemWarehouseHistories() != null ? rs.getItemWarehouseHistories().size() : 0,
                rs.getLots() != null ? rs.getLots().size() : 0,
                rs.getLotHistories() != null ? rs.getLotHistories().size() : 0);

        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inv_header_validate_transaction_required
                );
            }

            // Auto GR-PO tạo danh mục cùng transaction; không insert trong vòng tính.
            if (rs.getReceiptCatalogInserts() != null && !rs.getReceiptCatalogInserts().isEmpty()) {
                manualLotReceiptCustomRepo.processInsertCatalogs(connection, context, rs.getReceiptCatalogInserts());
            }

            // Fill ngày catalog trước khi tạo binding; mọi write dùng cùng connection
            // và chỉ chạy sau khi toàn bộ bước tính toán/validation đã hoàn tất.
            if (rs.getReceiptCatalogUpdates() != null && !rs.getReceiptCatalogUpdates().isEmpty()) {
                manualLotReceiptCustomRepo.processUpdateReceiptDates(connection, context, rs.getReceiptCatalogUpdates());
            }

            // Ghi binding trước LotMaster trên chính connection của transaction duyệt.
            // Không dùng JPA save trong vòng tính toán vì flush có thể chạy sau JDBC.
            if (rs.getLotBindings() != null && !rs.getLotBindings().isEmpty()) {
                lotBindingCustomRepo.processSaveAll(connection, context, rs.getLotBindings());
            }

            // Luu Hang hoa theo Nha may
            log.info("---> [SAVE][1] item_site: save {} records", rs.getItemSites() != null ? rs.getItemSites().size() : 0);
            itemSiteCustomRepo.processSaveAll(connection, context, rs.getItemSites());

            // Luu lich su Hang hoa theo Nha may
            log.info("---> [SAVE][2] item_site_history: save {} records", rs.getItemSiteHistories() != null ? rs.getItemSiteHistories().size() : 0);
            itemSiteHistoryCustomRepo.processSaveAll(connection, context, rs.getItemSiteHistories());

            // Luu lich su Ton kho
            log.info("---> [SAVE][3] item_warehouse_history: save {} records", rs.getItemWarehouseHistories() != null ? rs.getItemWarehouseHistories().size() : 0);
            itemWarehouseHistoryCustomRepo.processSaveAll(connection, context, rs.getItemWarehouseHistories());

            // Luu Lo
            log.info("---> [SAVE][4] lot_master: save {} records", rs.getLots() != null ? rs.getLots().size() : 0);
            lotMasterCustomRepo.processSaveAll(connection, context, rs.getLots());

            // Luu lich su Lo
            log.info("---> [SAVE][5] lot_history: save {} records", rs.getLotHistories() != null ? rs.getLotHistories().size() : 0);
            lotHistoryCustomRepo.processSaveAll(connection, context, rs.getLotHistories());

            // Luu tuy chinh (Neu can)
            saveBatchOptionAll(connection, context, invHeaderDTO, rs, isSourceOther);

            // GL sync đã được chuyển sang afterCommit trong processSync/processSyncForPos
            // để tránh lỗi REQUIRES_NEW đọc uncommitted status. Không gọi trực tiếp ở đây nữa.
//            if (syncGL && !SKIP_GL_SYNC.get() && invHeaderDTO != null && invHeaderDTO.getId() != null) {
//                integrationService.syncErpGL(context, invHeaderDTO.getId());
//            }

        } catch (RuntimeException e) {
            log.error("---> {}.calculate() ---> Catch: {}", AbstractCalculationHandler.class.getSimpleName(), e.getMessage(), e);
            throw e;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }


        // GR_PO: nhập hàng → sync po_receiving_balance
        // GI_RET: trả hàng NCC → cũng sync để cập nhật lại số dư nhận hàng
        boolean allowSyncPO =
                Objects.equals(invHeaderDTO.getApplication(), ApplicationConstants.Application.scm_po_service.getValue())
                        && Objects.equals(invHeaderDTO.getTransaction(), ApplicationConstants.TransactionType.GR.getValue());

        if (isSourceOther) {
            // Tong hop du lieu Item Warehouse
            log.info("---> [SAVE][8] summaryItemWarehouse() → {} histories", rs.getItemWarehouseHistories() != null ? rs.getItemWarehouseHistories().size() : 0);
            summaryItemWarehouse(context, rs.getItemWarehouseHistories());

            if (allowSyncPO) {
                log.info("---> [SAVE][9] poReceivingBalanceService.syncFromGrHeaderCodes() | transType={} refHeaderCodes={}",
                        invHeaderDTO.getTransType(), rs.getRefHeaderCodes());
                // Header mới được writer chốt sau calculation; chỉ đọc số dư PO khi đã commit.
                Set<String> codes = Set.copyOf(rs.getRefHeaderCodes());
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            poReceivingBalanceService.syncFromGrHeaderCodes(context, codes);
                        } catch (Exception e) {
                            log.error("Cannot sync PO receiving balances after commit: {}", e.getMessage(), e);
                        }
                    }
                });
            } else {
                log.info("---> [SAVE][9] poReceivingBalanceService.syncFromGrHeaderCodes() → SKIP (allowSyncPO=false)");
            }
        }
        log.info("---> [SAVE] AbstractCalculationHandler.saveBatchAll() | DONE");
    }

    protected abstract void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSourceOther
    );

    protected void summaryItemWarehouse(
            RequestContext context,
            List<ItemWarehouseHistoryDTO> historyDTOs
    ) {
        if (ObjectUtils.isEmpty(historyDTOs)) {
            return;
        }

        // Danh sach IDs
        List<Long> ids = historyDTOs.stream()
                .map(ItemWarehouseHistoryDTO::getId)
                .toList();

        log.info("""
                        ---> AbstractCalculationHandler.summaryItemWarehouse
                             IDs: {}
                        """,
                ids.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(", "))
        );

        // Push Event
        /*WarehouseSummaryEvent warehouseSummaryEvent = new WarehouseSummaryEvent(this, context.getCompanyId(), ids);
        eventPublisher.publishEvent(warehouseSummaryEvent);*/
    }

}
