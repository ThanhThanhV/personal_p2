package com.xdp.inv.handler.import_data;

import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.header.InventoryTransactionTime;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Slf4j
public abstract class AbstractImportHandler implements ImportHandler {

    @Autowired
    protected InvHeaderRepo invHeaderRepo;

    @Autowired
    protected LotMasterRepo lotMasterRepo;

    @Autowired
    protected InvHeaderCustomRepo invHeaderCustomRepo;

    @Autowired
    protected InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    protected InvAccountingCustomRepo invAccountingCustomRepo;

    @Autowired
    protected LotTransactionCustomRepo lotTransactionCustomRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected InvHeaderService invHeaderService;

    @Autowired
    protected MdInventoryCatalog mdCatalog;




    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected ItemSiteService itemSiteService;

    @Autowired
    protected LotService lotService;

    @Autowired
    protected InvAccountingService invAccountingService;

    @Autowired
    protected AccountUsageValidator accountUsageValidator;

    @Autowired
    protected MdItemExchangeService mdItemExchangeService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ExecuteErpMdService executeErpMdService;

    @Autowired
    protected UnitSharedService unitSharedService;

    @Autowired
    protected TransactionTypeSharedService transactionTypeSharedService;

    @Autowired
    protected ConfigService configService;

    @Autowired
    protected SerialFacade serialFacade;

    @Autowired
    protected LotAssignmentPolicyService lotAssignmentPolicyService;

    @Autowired
    protected TenantManager tenantManager;

    private DataSource springDataSource;

    @Autowired
    public void setSpringDataSource(DataSource springDataSource) {
        this.springDataSource = springDataSource;
    }

    @Autowired
    @Qualifier("ioPool")
    protected ExecutorService IO_POOL;

    @Autowired
    @Qualifier("cpuPool")
    protected ExecutorService CPU_POOL;

    @PreDestroy
    public void shutdownPools() {
        log.info("---> Shutting down common thread pools ---> AbstractImportHandler()");
        IO_POOL.shutdown();
        CPU_POOL.shutdown();
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return springDataSource;
        } catch (TenantNotFoundException e) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(e);
            throw failure;
        }
    }

    public static JsonObject getPeriod(RequestContext context, Instant date) throws Exception {
        return StaticContextAccessor.getBean(MasterDataService.class).fetchPeriod(context, date);
    }

    public RefTransactionResponse initData(RequestContext context, List<InvHeaderDTO> headers) {
        // 1. Lay du lieu
        IdCollector idCollector = collectAllIds(headers);

        // Thuc hien xu ly lay du lieu SiteCode tu WarehouseCode neu SiteCode rong
        Map<String, WarehouseDTO> resolvedWarehouses =
                resolveSiteFromWarehouse(context, headers, idCollector);

        // 2. Query tuan tu de dam bao tenant context va du lieu tham chieu khong bi mat
        RefTransactionResponse response = loadReferences(context, idCollector, resolvedWarehouses);

        // 3. Bo sung lay du lieu mo rong (ItemWarehouse, LotTransaction,...)
        enrichReferences(context, headers, idCollector, response);
        completeStorageReferences(context, idCollector, response);

        return response;
    }

    protected void resolveIdsFromCodes(RequestContext context, List<InvHeaderDTO> headers) {
        // Redundant blocking method removed to optimize performance.
        // Identifiers are already codes (String type) and are loaded in parallel in loadReferences().
    }

    private Map<String, WarehouseDTO> resolveSiteFromWarehouse(
            RequestContext context, List<InvHeaderDTO> headers, IdCollector idCollector
    ) {
        Map<String, WarehouseDTO> warehouseMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(idCollector.getWarehouseCodes())) {
            try {
                warehouseMap.putAll(loadReferenceMap(context, "warehouseDatabase",
                        () -> mdCatalog.warehousesByCodes(
                                context, idCollector.getWarehouseCodes())));
                if (ObjectUtils.isNotEmpty(warehouseMap)) {
                    for (InvHeaderDTO header : headers) {
                        if (ObjectUtils.isNotEmpty(getImportRecords(header))) {
                            for (BaseTransactionDTO transaction : getImportRecords(header)) {
                                if (ObjectUtils.isEmpty(transaction.getSiteCode()) && ObjectUtils.isNotEmpty(transaction.getWarehouseCode())) {
                                    WarehouseDTO wh = warehouseMap.get(transaction.getWarehouseCode());
                                    if (wh != null) {
                                        transaction.setSiteCode(wh.getSiteCode());
                                        transaction.setSiteName(wh.getSiteName());
                                        idCollector.addSiteCode(wh.getSiteCode());
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                log.error("---> Error resolving site from warehouse codes: ", e);
                throw e;
            }
        }
        return warehouseMap;
    }

    @Override
    public ImportResult importData(RequestContext context, List<InvHeaderDTO> headers) {
        if (ObjectUtils.isEmpty(headers) || headers.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ValidationCode.request_required);
        }
        boolean hasNullRecord = headers.stream()
                .map(this::getImportRecords)
                .anyMatch(records -> records.stream().anyMatch(Objects::isNull));
        if (hasNullRecord) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        ImportErrors errors = new ImportErrors();
        int successCount = 0;

        prepareImportHeaders(headers, context.getRequestTime());
        preprocessImportRecords(context, headers, errors);

        // Khoi tao va lay du lieu
        RefTransactionResponse response = initData(context, headers);
        // Import chỉ có header hoặc không nạp được Item chưa cần đọc cấu hình/tồn.
        // Dòng thiếu Item vẫn bị validator nghiệp vụ trả lỗi như hiện có.
        if (!response.getItemDTOMap().isEmpty()) {
            response.setStockLimitCheck(StaticContextAccessor.getBean(StockLimitService.class).prepare(context, response));
        }

        for (InvHeaderDTO header : headers) {
            // Header-only import duoc phep. Tung handler chi chan khi payload co
            // detail nhung lai dung sai contract (vi du dieu chuyen nhan transactions V2).
            validateImportStructure(header, errors);
            if (errors.getHeaders().containsKey(header.getCheckId())) {
                continue;
            }

            // Validate header
            validateHeader(header, response, errors);

            if (errors.getHeaders().containsKey(header.getCheckId())) {
                continue;
            }

            // Build du lieu Header
            initHeader(context, header);

            boolean hasTransactionError = false;
            // Mỗi đầu phiếu có tập khóa riêng. TRANSFER gọi business dùng chung response nên cũng reset tại đây.
            ValidateUtils.ItemStorageDuplicates duplicates = new ValidateUtils.ItemStorageDuplicates();
            response.setItemStorageDuplicates(new ValidateUtils.ItemStorageDuplicates());
            // Xu ly transactions
            for (BaseTransactionDTO transaction : getImportRecords(header)) {
                // Build du lieu Transaction
                initImportRecord(context, header, transaction);

                // Validate transaction
                validateImportRecord(header, transaction, response, errors);
                if (errors.getTransactions().containsKey(transaction.getCheckId())) {
                    hasTransactionError = true;
                    continue;
                }

                validateQuantityPolicy(context, transaction, response, errors);
                if (errors.getTransactions().containsKey(transaction.getCheckId())) {
                    hasTransactionError = true;
                    continue;
                }

                // Chỉ kiểm trùng khi tạo trực tiếp; chứng từ/dòng có tham chiếu không chặn trùng.
                if (StringUtils.isBlank(header.getRefCode()) && !duplicates.add(transaction, response)) {
                    errors.addTransaction(transaction.getCheckId(), "item",
                            ValidationCode.inv_header_duplicate_item_storage,
                            ValidateUtils.ItemStorageDuplicates.messageArgs(header.getCode(), transaction, response));
                    hasTransactionError = true;
                    continue;
                }

                // Xu ly nghiep vu Giao dich
                processImportRecord(context, header, transaction, response, errors);
                if (errors.getTransactions().containsKey(transaction.getCheckId())) {
                    hasTransactionError = true;
                    continue;
                }

                // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
                storeImportRecord(response, transaction);
            }

            if (hasTransactionError) {
                continue;
            }

            successCount++;
            response.getHeaderIds().add(header.getId());
        }

        if (errors.hasError()) {
            return ImportResult.errors(successCount, errors);
        }

        // Hook doi soat nghiep vu toan batch sau khi da resolve ID va base quantity.
        validatePreparedBatch(context, headers, response, errors);
        if (errors.hasError()) {
            return ImportResult.errors(successCount, errors);
        }

        // Luu du lieu
        saveBatchAll(context, headers, response);

        ImportErrors serialErrors = createSerialDrafts(context, headers);
        if (serialErrors.hasError()) {
            // InvHeaderService danh dau rollback tren TransactionTemplate khi nhan ket qua loi.
            errors.merge(serialErrors);
            return ImportResult.errors(successCount, errors);
        }

        ImportResult result = ImportResult.success(successCount);
        if (response.getStockLimitCheck() != null) {
            result.setStockLimit(response.getStockLimitCheck().result());
            StaticContextAccessor.getBean(StockLimitService.class).record(context,
                    headers.stream().map(InvHeaderDTO::getId).toList(), null, StockLimitHistoryCustomRepo.IMPORT,
                    response.getStockLimitCheck().result());
        }
        return result;
    }

    /**
     * Header, transaction, lot va serial cung nam trong transaction cua InvHeaderService#importData.
     * SerialFacade tu dinh tuyen GR/GI/TRANSFER; loai khong ho tro duoc bo qua an toan.
     */
    protected ImportErrors createSerialDrafts(RequestContext context, List<InvHeaderDTO> headers) {
        ImportErrors errors = new ImportErrors();
        headers.forEach(header -> {
            try {
                ImportResult result = serialFacade.createForImport(context, header);
                if (result != null && !result.isSuccess() && result.getErrors() != null) {
                    errors.merge(result.getErrors());
                }
            } catch (BusinessException exception) {
                if (Objects.equals(exception.getCode(), ValidationCode.inv_header_validate_persistence_failed.getCode())
                        || Objects.equals(exception.getCode(), ValidationCode.inv_header_validate_datasource_unavailable.getCode())
                        || Objects.equals(exception.getCode(), ValidationCode.inv_header_validate_transaction_required.getCode())) {
                    throw exception;
                }
                Long headerId = header == null ? null
                        : (header.getCheckId() != null ? header.getCheckId() : header.getId());
                errors.addHeaderText(headerId, "serial",
                        MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
            }
        });
        return errors;
    }

    public void initHeader(RequestContext context, InvHeaderDTO header) {
        if (header == null || ObjectUtils.isEmpty(header.getTransType())) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction_type);
        }
        String transType = header.getTransType().toUpperCase(Locale.ROOT);
        String transaction = resolveImportTransaction(transType);

        header.setId(SnowflakeId.getInstance().nextId());
        header.setTransaction(transaction);
        header.setCode(invHeaderService.generateCode(context, header));
        header.setDocumentNo(invHeaderService.generateDocumentNo(context, header));
        header.setCompanyId(context.getCompanyId());
        header.setCreateBy(context.getRequester());
        header.setUpdateBy(context.getRequester());
        header.setCreateDate(context.getRequestTime());
        header.setModifiedDate(context.getRequestTime());
        header.setStatus(ApplicationConstants.STATUS_NEW);
        header.setNew(true);
    }

    public void initTransaction(RequestContext context, InvHeaderDTO header, InvTransactionDTO transaction) {
        BigDecimal quantity = Optional.ofNullable(transaction.getQuantity())
                .orElse(BigDecimal.ZERO);

        BigDecimal unitCost = Optional.ofNullable(transaction.getUnitCost())
                .orElse(BigDecimal.ZERO);

        transaction.setTotalAmount(quantity.multiply(unitCost));
        Long checkId = transaction.getCheckId() != null
                ? transaction.getCheckId()
                : transaction.getId() != null
                ? transaction.getId()
                : SnowflakeId.getInstance().nextId();
        transaction.setCheckId(checkId);
        transaction.setId(SnowflakeId.getInstance().nextId());
        transaction.setSiteCode(transaction.getSiteCode());
        transaction.setInvHeaderId(header.getId());
        transaction.setCompanyId(context.getCompanyId());
        transaction.setCreateBy(context.getRequester());
        transaction.setUpdateBy(context.getRequester());
        transaction.setCreateDate(context.getRequestTime());
        transaction.setModifiedDate(context.getRequestTime());
        transaction.setStatus(ApplicationConstants.STATUS_ACTIVE);
        transaction.setNew(true);
    }

    protected List<? extends BaseTransactionDTO> getImportRecords(InvHeaderDTO header) {
        return Optional.ofNullable(header.getTransactions()).orElseGet(List::of);
    }

    /**
     * Validate cấu trúc detail đặc thù; mặc định cho phép import chỉ có header.
     */
    protected void validateImportStructure(InvHeaderDTO header, ImportErrors errors) {
        // No-op.
    }

    /**
     * Chuẩn hóa record đặc thù trước collect reference; mặc định không xử lý.
     */
    protected void preprocessImportRecords(
            RequestContext context, List<InvHeaderDTO> headers, ImportErrors errors
    ) {
        // No-op.
    }

    private void prepareImportHeaders(List<InvHeaderDTO> headers, Instant requestTime) {
        headers.forEach(header -> {
            // Route handler quyết định ghép giờ; GR giữ nguyên ngày giờ nguồn, batch GI dùng chung giờ nhận.
            header.setTransDate(InventoryTransactionTime.fillMidnight(
                    header.getNullableTransDate(), requestTime, getType().getValue()));
            getImportRecords(header).forEach(record -> {
                if (record.getCheckId() == null) {
                    record.setCheckId(record.getId() != null
                            ? record.getId() : SnowflakeId.getInstance().nextId());
                }
            });
        });
    }

    /**
     * Resolve transaction routing từ snapshot type của Master Data.
     */
    protected String resolveImportTransaction(String transType) {
        return (transType.equals(ApplicationConstants.TransactionType.ADJ_IN.getValue())
                || transType.equals(ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                ? transType
                : transType.split(ApplicationConstants.Symbol.HYPHEN.getValue())[0];
    }

    /**
     * Cho phép handler chuyên biệt khai báo alias type tương thích.
     */
    protected boolean supportsImportTransaction(String transactionType) {
        return getType().name().equalsIgnoreCase(transactionType);
    }

    /**
     * Kiem tra loai nghiep vu day du tu Master Data truoc khi route import.
     *
     * <p>Mac dinh giu tuong thich voi cac handler cu theo nhom GR/GI. Handler
     * chuyen biet co the override de yeu cau dung chinh xac subtype, vi du
     * GI-MATERIAL khong duoc nhan nham transCode cua GI-SO.</p>
     */
    protected boolean supportsImportTransType(String transType, String transactionType) {
        return supportsImportTransaction(transactionType);
    }

    protected void initImportRecord(
            RequestContext context, InvHeaderDTO header, BaseTransactionDTO record
    ) {
        initTransaction(context, header, (InvTransactionDTO) record);
    }

    protected void validateImportRecord(
            InvHeaderDTO header, BaseTransactionDTO record,
            RefTransactionResponse response, ImportErrors errors
    ) {
        validateTransaction(header, (InvTransactionDTO) record, response, errors);
    }

    protected void processImportRecord(
            RequestContext context, InvHeaderDTO header, BaseTransactionDTO record,
            RefTransactionResponse response, ImportErrors errors
    ) {
        processBusinessTransaction(context, header, (InvTransactionDTO) record, response, errors);
    }

    private void validateQuantityPolicy(
            RequestContext context,
            BaseTransactionDTO record,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        if (record.getQuantity() == null || record.getQuantity().compareTo(BigDecimal.ZERO) == 0
                || record.getUnit() == null) {
            return;
        }
        ItemDTO item = response.getItemDTOMap().get(record.getItemCode());
        if (item == null || item.getUnit() == null) {
            return;
        }
        try {
            record.setBaseQuantity(mdItemExchangeService.convertQuantity(
                    item.getId(), record.getUnit(), item.getUnit(), record.getQuantity(), item));
        } catch (BusinessException exception) {
            errors.addTransactionText(record.getCheckId(), "quantity", exception.getMessage());
        }
    }

    protected void storeImportRecord(RefTransactionResponse response, BaseTransactionDTO record) {
        InvTransactionDTO transaction = (InvTransactionDTO) record;
        response.getInvTransactionDTOMap().put(transaction.getId(), transaction);
    }

    protected void processBusinessTransaction(
            RequestContext context,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        throw new UnsupportedOperationException("Import record processor is not configured");
    }

    protected void validatePreparedBatch(
            RequestContext context,
            List<InvHeaderDTO> headers,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        // Mac dinh khong co doi soat toan batch.
    }

    /**
     * Validate va chuan hoa unit cua dong import truoc khi doi chieu master data.
     * Null duoc giu nguyen cho cac import handler co co che fallback hien tai.
     */
    protected boolean validateAndNormalizeImportUnit(
            String unit,
            Consumer<String> normalizedUnitSetter,
            Long checkId,
            String field,
            ImportErrors errors
    ) {
        if (unit == null) {
            return true;
        }

        String message = CodeValidator.checkValidateUnit(unit);
        if (message != null) {
            errors.addTransactionText(checkId, field, message);
            return false;
        }

        normalizedUnitSetter.accept(CodeValidator.normalizeUnit(unit));
        return true;
    }

    private IdCollector collectAllIds(List<InvHeaderDTO> headers) {
        IdCollector idCollector = new IdCollector();

        // IdCollector uses ordinary collections. Mutating one collector from
        // multiple pool threads may silently lose reference codes under load.
        headers.forEach(header -> {
            if (header.getId() == null) {
                header.setId(SnowflakeId.getInstance().nextId());
            }
            header.setCheckId(header.getId());
            idCollector.addTransCode(header.getTransCode());
            idCollector.addDate(header.getNullableTransDate());

            for (BaseTransactionDTO transaction : getImportRecords(header)) {
                if (transaction.getId() == null) {
                    transaction.setId(SnowflakeId.getInstance().nextId());
                }
                transaction.setCheckId(transaction.getId());
                idCollector.addLocationCode(transaction.getLocationCode());
                idCollector.addLocationId(transaction.getLocationId());
                idCollector.addItemCode(transaction.getItemCode());
                idCollector.addWarehouseCode(transaction.getWarehouseCode());
                idCollector.addWarehouseId(transaction.getWarehouseId());
                idCollector.addSiteCode(transaction.getSiteCode());
                idCollector.addSiteId(transaction.getSiteId());
                idCollector.addRefCode(transaction.getRefCode());
            }
        });

        return idCollector;
    }

    // Lay du lieu dung chung trong DB tuan tu
    protected RefTransactionResponse loadReferences(
            RequestContext context,
            IdCollector idCollector
    ) {
        return loadReferences(context, idCollector, Map.of());
    }

    private RefTransactionResponse loadReferences(
            RequestContext context,
            IdCollector idCollector,
            Map<String, WarehouseDTO> resolvedWarehouses
    ) {
        RefTransactionResponse response = new RefTransactionResponse();

        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            log.info(
                    "---> AbstractImportHandler.loadReferences() | companyId={} | dates={} | transCodes={} | itemCodes={} | siteCodes={} | warehouseCodes={}",
                    context.getCompanyId(), idCollector.getDates(), idCollector.getTransCodes(),
                    idCollector.getItemCodes(), idCollector.getSiteCodes(), idCollector.getWarehouseCodes());

            // Lay danh sach du lieu Unit Info
            UnitInfo unitInfo = loadReference(context, "unitInfo",
                    () -> unitSharedService.getUnitBaseInfo(context.getCompanyId()));

            // Lay danh sach du lieu Ky ngan sach
            Map<String, PeriodDTO> periods = loadReference(context, "period",
                    () -> executeErpMdService.getPeriodByMap(context, idCollector.getDates()));

            // Lay danh sach du lieu check Dong mo Ky ngan sach
            Map<String, CheckPeriodDTO> checkPeriods = loadReference(context, "checkPeriod",
                    () -> executeErpMdService.getCheckPeriodByMap(
                            context, ApplicationConstants.MODULE_ID.INV.name(), idCollector.getDates()));

            // Lay danh sach du lieu Loai giao dich
            Map<String, TransactionTypeDTO> transactionTypes = loadReference(context, "transactionType",
                    () -> supportService.getTransactionTypeMap(context, idCollector.getTransCodes()));

            // Lay danh sach du lieu Item
            Set<String> filterItemCodes = idCollector.getItemCodes();
            Map<String, ItemDTO> items = loadReferenceMap(context, "itemDatabase",
                    () -> mdCatalog.itemsWithExchangesByCodes(context, filterItemCodes));

            // Lay danh sach du lieu Site
            Set<String> siteCodes = idCollector.getSiteCodes();
            Map<String, SiteDTO> sites = loadReferenceMap(context, "siteDatabase",
                    () -> mdCatalog.sitesByCodes(context, siteCodes));

            // Lay du lieu Item Warehouse
            Set<String> warehouseCodes = idCollector.getWarehouseCodes();
            Map<String, WarehouseDTO> warehouses = new HashMap<>(resolvedWarehouses);
            Set<String> missingWarehouseCodes = new HashSet<>(warehouseCodes);
            missingWarehouseCodes.removeAll(warehouses.keySet());
            if (ObjectUtils.isNotEmpty(missingWarehouseCodes)) {
                warehouses.putAll(loadReferenceMap(context, "warehouseDatabase",
                        () -> mdCatalog.warehousesByCodes(context, missingWarehouseCodes)));
            }

            // Result
            response.setUnitInfo(unitInfo);
            response.setPeriodDTOMap(periods);
            response.setCheckPeriodDTOMap(checkPeriods);
            response.setTransactionTypeDTOMap(transactionTypes);
            response.setItemDTOMap(items);
            response.setSiteDTOMap(sites);
            response.setWarehouseDTOMap(warehouses);
            response.setPostableAccountCodes(accountUsageValidator.loadPostableAccountCodes(
                    context, getClass().getSimpleName() + ".loadReferences"));

            // Cau hinh theo Hang hoa hoac Nha may
            response.setCompany(configService.isCompany(context));

            return response;
        } catch (TenantNotFoundException e) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(e);
            throw failure;
        }
    }

    private <T> T loadReference(
            RequestContext context, String referenceName, Supplier<T> supplier
    ) {
        try {
            T data = supplier.get();
            log.info(
                    "---> AbstractImportHandler.loadReferences() | source={} | companyId={} | data={}",
                    referenceName, context.getCompanyId(), data);
            return data;
        } catch (Exception exception) {
            log.error(
                    "---> AbstractImportHandler.loadReferences() | source={} | companyId={} | error={}",
                    referenceName, context.getCompanyId(), exception.getMessage(), exception);
            throw exception;
        }
    }

    private <T> Map<String, T> loadReferenceMap(
            RequestContext context,
            String referenceName,
            Supplier<Map<String, T>> supplier
    ) {
        Map<String, T> data = loadReference(context, referenceName, supplier);
        if (data == null) {
            log.error(
                    "---> AbstractImportHandler.loadReferences() | source={} | companyId={} | error=null response",
                    referenceName, context.getCompanyId());
            return Map.of();
        }
        return data;
    }

    protected void enrichReferences(
            RequestContext context,
            List<InvHeaderDTO> headers,
            IdCollector idCollector,
            RefTransactionResponse response
    ) {
        // Mac dinh trong, child override khi can
    }

    protected void completeStorageReferences(
            RequestContext context,
            IdCollector collector,
            RefTransactionResponse response
    ) {
        Map<String, WarehouseLocationDTO> locations =
                new HashMap<>(response.getWarehouseLocationDTOMap());
        Set<String> missingLocationCodes = new HashSet<>(collector.getLocationCodes());
        missingLocationCodes.removeAll(locations.keySet());
        Map<String, WarehouseLocationDTO> locationsByCode =
                mdCatalog.locationsByCodes(context, missingLocationCodes);
        if (ObjectUtils.isNotEmpty(locationsByCode)) {
            locations.putAll(locationsByCode);
        }

        Set<Long> missingLocationIds = new HashSet<>(collector.getLocationIds());
        locations.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseLocationDTO::getId)
                .filter(Objects::nonNull)
                .forEach(missingLocationIds::remove);
        Map<Long, WarehouseLocationDTO> locationsById =
                mdCatalog.locationsByIds(context, missingLocationIds);
        if (ObjectUtils.isNotEmpty(locationsById)) {
            locationsById.values().stream()
                    .filter(Objects::nonNull)
                    .filter(location -> ObjectUtils.isNotEmpty(location.getCode()))
                    .forEach(location -> locations.put(location.getCode(), location));
        }
        response.setWarehouseLocationDTOMap(locations);

        Set<String> warehouseCodes = new HashSet<>(collector.getWarehouseCodes());
        Set<Long> warehouseIds = new HashSet<>(collector.getWarehouseIds());
        locations.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseLocationDTO::getWarehouseCode)
                .filter(ObjectUtils::isNotEmpty)
                .forEach(warehouseCodes::add);
        locations.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseLocationDTO::getWarehouseId)
                .filter(Objects::nonNull)
                .forEach(warehouseIds::add);

        Map<String, WarehouseDTO> warehouses =
                new HashMap<>(response.getWarehouseDTOMap());
        warehouseCodes.removeAll(warehouses.keySet());
        Map<String, WarehouseDTO> warehousesByCode =
                mdCatalog.warehousesByCodes(context, warehouseCodes);
        if (ObjectUtils.isNotEmpty(warehousesByCode)) {
            warehouses.putAll(warehousesByCode);
        }

        warehouses.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseDTO::getId)
                .filter(Objects::nonNull)
                .forEach(warehouseIds::remove);
        Map<Long, WarehouseDTO> warehousesById =
                mdCatalog.warehousesByIds(context, warehouseIds);
        if (ObjectUtils.isNotEmpty(warehousesById)) {
            warehousesById.values().stream()
                    .filter(Objects::nonNull)
                    .filter(warehouse -> ObjectUtils.isNotEmpty(warehouse.getCode()))
                    .forEach(warehouse -> warehouses.put(warehouse.getCode(), warehouse));
        }
        response.setWarehouseDTOMap(warehouses);

        Set<String> siteCodes = new HashSet<>(collector.getSiteCodes());
        Set<Long> siteIds = new HashSet<>(collector.getSiteIds());
        warehouses.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseDTO::getSiteCode)
                .filter(ObjectUtils::isNotEmpty)
                .forEach(siteCodes::add);
        warehouses.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseDTO::getSiteId)
                .filter(Objects::nonNull)
                .forEach(siteIds::add);

        Map<String, SiteDTO> sites = new HashMap<>(response.getSiteDTOMap());
        siteCodes.removeAll(sites.keySet());
        if (ObjectUtils.isNotEmpty(siteCodes)) {
            sites.putAll(loadReferenceMap(context, "siteDatabase",
                    () -> mdCatalog.sitesByCodes(context, siteCodes)));
        }

        sites.values().stream()
                .filter(Objects::nonNull)
                .map(SiteDTO::getId)
                .filter(Objects::nonNull)
                .forEach(siteIds::remove);
        Map<Long, SiteDTO> sitesById = mdCatalog.sitesByIds(context, siteIds);
        if (ObjectUtils.isNotEmpty(sitesById)) {
            sitesById.values().stream()
                    .filter(Objects::nonNull)
                    .filter(site -> ObjectUtils.isNotEmpty(site.getCode()))
                    .forEach(site -> sites.put(site.getCode(), site));
        }
        response.setSiteDTOMap(sites);
    }

    private void validateHeader(
            InvHeaderDTO header,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        Long checkId = header.getId();
        String transCode = header.getTransCode();

        if (ObjectUtils.isEmpty(transCode)) {
            errors.addHeader(checkId, "transCode", ValidationCode.inv_header_validate_required_trans_code);
            return;
        }

        TransactionTypeDTO transactionTypeDTO = Optional.ofNullable(response.getTransactionTypeDTOMap())
                .orElseGet(Map::of)
                .get(transCode);
        if (ObjectUtils.isEmpty(transactionTypeDTO)) {
            errors.addHeader(checkId, "transCode", ValidationCode.inv_header_validate_not_found_trans_code);
            return;
        }

        header.setTransType(transactionTypeDTO.getType());

        // Validate that the transaction type prefix matches the current import handler type
        String transType = transactionTypeDTO.getType();
        if (ObjectUtils.isEmpty(transType)) {
            errors.addHeader(checkId, "transCode", ValidationCode.inv_header_validate_not_found_transaction_type);
            return;
        }
        transType = transType.toUpperCase();
        String transactionType = (transType.equals(ApplicationConstants.TransactionType.ADJ_IN.getValue()) ||
                transType.equals(ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                ? transType
                : transType.split(ApplicationConstants.Symbol.HYPHEN.getValue())[0];

        if (!supportsImportTransType(transType, transactionType)) {
            errors.addHeader(checkId, "transCode", ValidationCode.inv_header_validate_not_equals_transaction);
            return;
        }

        // Don vi tinh
        UnitInfo unitInfo = response.getUnitInfo();
        if (ObjectUtils.isEmpty(header.getCurrency())) {
            header.setCurrency(
                    ObjectUtils.isNotEmpty(unitInfo) && ObjectUtils.isNotEmpty(unitInfo.getCode())
                            ? unitInfo.getCode()
                            : "VND"
            );
            header.setExchangeRate(BigDecimal.ONE);
        }
        if (ObjectUtils.isNotEmpty(unitInfo)
                && Objects.equals(unitInfo.getCode(), header.getCurrency())
                && unitInfo.isBase()) {
            header.setExchangeRate(BigDecimal.ONE);
        }

        Instant documentDate = header.getDocumentDate();
        String currency = header.getCurrency();
        String invoiceNo = header.getInvoiceNo();

        // Validate transDate
        validateHeaderTransDate(header, checkId, response, errors);

        if (ObjectUtils.isEmpty(documentDate)) {
            errors.addHeader(checkId, "documentDate", ValidationCode.inv_header_validate_required_document_date);
        }
        if (ObjectUtils.isEmpty(currency)) {
            errors.addHeader(checkId, "currency", ValidationCode.inv_header_validate_required_currency);
        }
        if (ObjectUtils.isEmpty(header.getPeriod())) {
            errors.addHeader(checkId, "period", ValidationCode.inv_header_validate_required_period);
        }
        if (ObjectUtils.isNotEmpty(invoiceNo) && invoiceNo.length() > 255) {
            errors.addHeader(checkId, "invoiceNo", ValidationCode.inv_header_validate_max_length_invoice_no);
        }
    }

    private void validateHeaderTransDate(InvHeaderDTO header,
                                         Long checkId,
                                         RefTransactionResponse response,
                                         ImportErrors errors
    ) {
        // getTransDate() cua DTO co fallback Instant.now(); import phai doc gia
        // tri raw de khong bien input null thanh ngay hien tai va bo qua validate.
        Instant transDate = header.getNullableTransDate();

        if (ObjectUtils.isEmpty(transDate)) {
            errors.addHeader(checkId, "transDate", ValidationCode.inv_header_validate_required_trans_date);
            return;
        }

        String formatDate = DateUtils.formatDate(transDate, DateUtils.PATTERN_DATE_FORMAT_DMY);

        // 1. Gan ky hach toan
        PeriodDTO periodDTO = Optional.ofNullable(response.getPeriodDTOMap())
                .orElseGet(Map::of)
                .get(formatDate);
        if (ObjectUtils.isEmpty(periodDTO) || ObjectUtils.isEmpty(periodDTO.getCode())) {
            errors.addHeader(checkId, "period", ValidationCode.inv_header_validate_not_found_period);
        } else {
            header.setPeriod(periodDTO.getCode());
        }

        // 2. Check dong / mo ky
        CheckPeriodDTO checkPeriodDTO = Optional.ofNullable(response.getCheckPeriodDTOMap())
                .orElseGet(Map::of)
                .get(formatDate);
        if (ObjectUtils.isEmpty(checkPeriodDTO)) {
            errors.addHeader(checkId, "period", ValidationCode.inv_header_validate_not_found_check_period);
        } else if (!checkPeriodDTO.isOpen()) {
            errors.addHeader(checkId, "period", ValidationCode.data_has_closed_period);
        }
    }

    private void validateTransaction(
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        Long checkId = transaction.getCheckId();
        String itemId = transaction.getItemCode();
        String locationId = transaction.getLocationCode();

        if (!validateAndNormalizeImportUnit(
                transaction.getUnit(), transaction::setUnit,
                checkId, "unit", errors
        )) {
            return;
        }

        if (ObjectUtils.isEmpty(transaction.getItemCode())) {
            errors.addTransaction(checkId, "item", ValidationCode.inv_header_validate_required_item_code);
            return;
        }
        //  Kiem tra co phai Loai dieu chinh khong?
        boolean isAdjust = header.getTransaction().contains(ApplicationConstants.TransactionType.ADJ.getValue());

        if (!isAdjust
                && (ObjectUtils.isEmpty(transaction.getQuantity())
                || transaction.getQuantity().compareTo(BigDecimal.ZERO) <= 0)) {

            errors.addTransaction(
                    checkId,
                    "quantity",
                    ValidationCode.transaction_validate_not_blank_quantity
            );
        }

        //  Kiem tra co phai nhap kho khong?
        boolean isGr = header.getTransaction().contains(TransactionType.GR.getValue());
        if (isGr && ObjectUtils.isEmpty(transaction.getUnitCost())) {
            errors.addTransaction(checkId, "unitCost", ValidationCode.transaction_validate_not_blank_unit_cost);
        }

        ItemDTO itemDTO = Optional.ofNullable(response.getItemDTOMap())
                .orElseGet(Map::of)
                .get(itemId);
        if (itemDTO == null || ObjectUtils.isEmpty(itemDTO.getId())) {
            errors.addTransaction(checkId, "item", ValidationCode.item_validate_not_found);
            return;
        }
        ValidationCode itemError = ValidateUtils.inventoryItemError(itemDTO);
        if (itemError != null) {
            errors.addTransaction(checkId, "item", itemError, itemDTO.getCode());
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            errors.addTransaction(checkId, "item", ValidationCode.item_validate_check_with_stock);
            return;
        }
        // Import thường chỉ truyền mã hàng; phải snapshot ID đã resolve trước khi sinh lot_transaction.
        transaction.setItemId(itemDTO.getId());
        transaction.setItemCode(itemDTO.getCode());
        transaction.setPricingMethod(itemDTO.getPricingMethod());
        transaction.setStandardCost(itemDTO.getStandardCost());
        if (ObjectUtils.isEmpty(itemDTO.getUnit())) {
            errors.addTransaction(checkId, "unit",
                    ValidationCode.item_validate_not_found_unit_base);
            return;
        }
        String baseUnit = CodeValidator.validateAndNormalizeUnit(itemDTO.getUnit());
        transaction.setUnitBase(baseUnit);
        // Import la luong nhap noi bo nen unit null duoc mac dinh theo don vi
        // goc cua Item. Khong ap dung fallback nay cho sync lien service vi sync
        // phai bat loi khi he thong nguon khong gui don vi giao dich.
        if (transaction.getUnit() == null) {
            transaction.setUnit(baseUnit);
        }

        // Don vi tinh
        Set<String> units = new HashSet<>();
        units.add(baseUnit);

        List<ItemExchangeDTO> exchanges = itemDTO.getExchanges();
        if (ObjectUtils.isNotEmpty(exchanges)) {
            exchanges.stream()
                    .filter(Objects::nonNull)
                    .filter(exchange -> !Objects.equals(
                            exchange.getStatus(), ApplicationConstants.STATUS_INACTIVE))
                    .forEach(exchange -> {
                        if (ObjectUtils.isNotEmpty(exchange.getFromUnit())) {
                            units.add(CodeValidator.normalizeUnit(exchange.getFromUnit()));
                        }
                        if (ObjectUtils.isNotEmpty(exchange.getToUnit())) {
                            units.add(CodeValidator.normalizeUnit(exchange.getToUnit()));
                        }
                    });
        }
        if (!units.contains(transaction.getUnit())) {
            errors.addTransaction(checkId, "unit", ValidationCode.transaction_validate_not_found_unit);
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();
        ValidateUtils.resolveWarehouseOrLocation(null, transaction, response, true, infoMessages, checkId, "location", null);
        if (!infoMessages.isEmpty()) {
            errors.addTransactionErrors(infoMessages);
        }
    }

    protected void saveBatchAll(RequestContext context, List<InvHeaderDTO> headers, RefTransactionResponse response) {
        ValidateUtils.normalizeStorageForPersistence(response);
        // List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(response.getInvTransactionDTOMap().values());
        // List<ItemWarehouseDTO> itemWarehouseDTOs = new ArrayList<>(response.getItemWarehouseDTOMap().values());

        //
        DataSource dataSource = getDataSource(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
                throw new BusinessException(ValidationCode.inv_header_validate_transaction_required);
            }

            // Luu du lieu Giao dich
            savePrimaryRecords(connection, context, response);

            // Luu du lieu Ton kho
            // itemWarehouseCustomRepo.processSaveAll(connection, context, itemWarehouseDTOs);

            // Luu du lieu khac
            saveBatchOtherAll(connection, context, response);

            // Tính tổng theo batch trước, mỗi đầu phiếu chỉ được ghi một lần cuối.
            invHeaderCustomRepo.processSaveAllWithTotals(connection, context, headers);

        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", AbstractImportHandler.class.getSimpleName(), e.getMessage(), e);
            if (e instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_persistence_failed);
            failure.initCause(e);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

    }

    protected void savePrimaryRecords(
            Connection connection, RequestContext context, RefTransactionResponse response
    ) {
        List<InvTransactionDTO> records = new ArrayList<>(response.getInvTransactionDTOMap().values());
        if (ObjectUtils.isNotEmpty(records)) {
            invTransactionCustomRepo.processSaveAll(connection, context, records);
        }
    }

    protected abstract void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response);

}
