package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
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
    protected WarehouseService warehouseService;

    @Autowired
    protected ItemService itemService;

    @Autowired
    protected SiteService siteService;

    @Autowired
    protected WarehouseLocationService warehouseLocationService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected ItemSiteService itemSiteService;

    @Autowired
    protected LotService lotService;

    @Autowired
    protected InvAccountingService invAccountingService;

    @Autowired
    protected ItemExchangeService itemExchangeService;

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
    protected SiteClient siteClient;

    @Autowired
    protected WarehouseClient warehouseClient;

    @Autowired
    protected ItemClient itemClient;

    @Autowired
    protected TenantManager tenantManager;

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
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> AbstractImportHandler.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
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
                warehouseMap.putAll(loadMapWithDbFallback(
                        context, "warehouse", idCollector.getWarehouseCodes(),
                        () -> warehouseClient.getMapByCodes(context, idCollector.getWarehouseCodes()),
                        missingCodes -> warehouseService.findMapByCodes(context, missingCodes)));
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
            }
        }
        return warehouseMap;
    }

    @Override
    public ImportResult importData(RequestContext context, List<InvHeaderDTO> headers) {
        ImportErrors errors = new ImportErrors();
        int successCount = 0;

        // Khoi tao va lay du lieu
        RefTransactionResponse response = initData(context, headers);

        for (InvHeaderDTO header : headers) {
            // Validate header
            try {
                validateHeader(header, response, errors);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            if (errors.getHeaders().containsKey(header.getCheckId())) {
                continue;
            }

            // Build du lieu Header
            initHeader(context, header);

            boolean hasTransactionError = false;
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

                // Xu ly nghiep vu Giao dich
                processImportRecord(context, header, transaction, response, errors);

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

        // Luu du lieu
        saveBatchAll(context, headers, response);

        return ImportResult.success(successCount);
    }

    public void initHeader(RequestContext context, InvHeaderDTO header) {
        String transType = header.getTransType().toUpperCase();
        String transaction =
                (transType.equals(ApplicationConstants.TransactionType.ADJ_IN.getValue()) ||
                        transType.equals(ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                        ? transType
                        : transType.split(ApplicationConstants.Symbol.HYPHEN.getValue())[0];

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
        transaction.setCheckId(transaction.getId());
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
                    idCollector.addDate(header.getTransDate());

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
            Map<String, ItemDTO> items = loadMapWithDbFallback(
                    context, "item", filterItemCodes,
                    () -> itemClient.getMapByCodes(context, filterItemCodes),
                    missingCodes -> itemService.findMapByCodes(context, missingCodes));

            // Lay danh sach du lieu Site
            Set<String> siteCodes = idCollector.getSiteCodes();
            Map<String, SiteDTO> sites = loadMapWithDbFallback(
                    context, "site", siteCodes,
                    () -> siteClient.getMapByCodes(context, siteCodes),
                    missingCodes -> siteService.findMapByCodes(context, missingCodes));

            // Lay du lieu Item Warehouse
            Set<String> warehouseCodes = idCollector.getWarehouseCodes();
            Map<String, WarehouseDTO> warehouses = new HashMap<>(resolvedWarehouses);
            Set<String> missingWarehouseCodes = new HashSet<>(warehouseCodes);
            missingWarehouseCodes.removeAll(warehouses.keySet());
            warehouses.putAll(loadMapWithDbFallback(
                    context, "warehouse", missingWarehouseCodes,
                    () -> warehouseClient.getMapByCodes(context, missingWarehouseCodes),
                    missingCodes -> warehouseService.findMapByCodes(context, missingCodes)));

            // Result
            response.setUnitInfo(unitInfo);
            response.setPeriodDTOMap(periods);
            response.setCheckPeriodDTOMap(checkPeriods);
            response.setTransactionTypeDTOMap(transactionTypes);
            response.setItemDTOMap(items);
            response.setSiteDTOMap(sites);
            response.setWarehouseDTOMap(warehouses);

            // Cau hinh theo Hang hoa hoac Nha may
            response.setCompany(configService.isCompany(context));

            return response;
        } catch (Exception e) {
            throw new BusinessException("---> Failed to load reference data", e);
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

    protected <T> Map<String, T> loadMapWithDbFallback(
            RequestContext context,
            String referenceName,
            Set<String> requestedCodes,
            Supplier<Map<String, T>> clientLoader,
            Function<Set<String>, Map<String, T>> databaseLoader
    ) {
        if (ObjectUtils.isEmpty(requestedCodes)) {
            return Map.of();
        }

        Map<String, T> result = new HashMap<>();
        try {
            Map<String, T> clientData = clientLoader.get();
            if (ObjectUtils.isNotEmpty(clientData)) {
                result.putAll(clientData);
            }
            log.info(
                    "---> AbstractImportHandler.loadReferences() | source={}Client | companyId={} | requestedCodes={} | data={}",
                    referenceName, context.getCompanyId(), requestedCodes, clientData);
        } catch (Exception exception) {
            log.error(
                    "---> AbstractImportHandler.loadReferences() | source={}Client | companyId={} | requestedCodes={} | error={} | fallback=database",
                    referenceName, context.getCompanyId(), requestedCodes, exception.getMessage(), exception);
        }

        Set<String> missingCodes = new HashSet<>(requestedCodes);
        missingCodes.removeAll(result.keySet());
        if (missingCodes.isEmpty()) {
            return result;
        }
        log.warn(
                "---> AbstractImportHandler.loadReferences() | source={}Client | companyId={} | missingCodes={} | fallback=database",
                referenceName, context.getCompanyId(), missingCodes);

        Map<String, T> databaseData;
        try {
            databaseData = databaseLoader.apply(missingCodes);
        } catch (Exception exception) {
            log.error(
                    "---> AbstractImportHandler.loadReferences() | source={}Database | companyId={} | requestedCodes={} | error={}",
                    referenceName, context.getCompanyId(), missingCodes, exception.getMessage(), exception);
            throw exception;
        }
        if (ObjectUtils.isNotEmpty(databaseData)) {
            result.putAll(databaseData);
        }
        log.info(
                "---> AbstractImportHandler.loadReferences() | source={}Database | companyId={} | missingCodes={} | data={}",
                referenceName, context.getCompanyId(), missingCodes, databaseData);

        Set<String> unresolvedCodes = new HashSet<>(requestedCodes);
        unresolvedCodes.removeAll(result.keySet());
        if (ObjectUtils.isNotEmpty(unresolvedCodes)) {
            log.error(
                    "---> AbstractImportHandler.loadReferences() | source={} | companyId={} | requestedCodes={} | loadedCodes={} | unresolvedCodes={}",
                    referenceName, context.getCompanyId(), requestedCodes, result.keySet(), unresolvedCodes);
        }
        return result;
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
                warehouseLocationService.getByCodes(context, missingLocationCodes);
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
                warehouseLocationService.getMapByIds(context, missingLocationIds);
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
                warehouseService.getMapByCodes(context, warehouseCodes);
        if (ObjectUtils.isNotEmpty(warehousesByCode)) {
            warehouses.putAll(warehousesByCode);
        }

        warehouses.values().stream()
                .filter(Objects::nonNull)
                .map(WarehouseDTO::getId)
                .filter(Objects::nonNull)
                .forEach(warehouseIds::remove);
        Map<Long, WarehouseDTO> warehousesById =
                warehouseService.getMapByIds(context, warehouseIds);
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
        sites.putAll(loadMapWithDbFallback(
                context, "site", siteCodes,
                () -> siteClient.getMapByCodes(context, siteCodes),
                missingCodes -> siteService.findMapByCodes(context, missingCodes)));

        sites.values().stream()
                .filter(Objects::nonNull)
                .map(SiteDTO::getId)
                .filter(Objects::nonNull)
                .forEach(siteIds::remove);
        Map<Long, SiteDTO> sitesById = siteClient.getMapByIds(context, siteIds);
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

        TransactionTypeDTO transactionTypeDTO = response.getTransactionTypeDTOMap().get(transCode);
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

        if (!getType().name().equalsIgnoreCase(transactionType)) {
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
        Instant transDate = header.getTransDate();

        if (ObjectUtils.isEmpty(transDate)) {
            errors.addHeader(checkId, "transDate", ValidationCode.inv_header_validate_required_trans_date);
            return;
        }

        String formatDate = DateUtils.formatDate(transDate, DateUtils.PATTERN_DATE_FORMAT_DMY);

        // 1. Gan ky hach toan
        PeriodDTO periodDTO = response.getPeriodDTOMap().get(formatDate);
        if (ObjectUtils.isEmpty(periodDTO) || ObjectUtils.isEmpty(periodDTO.getCode())) {
            errors.addHeader(checkId, "period", ValidationCode.inv_header_validate_not_found_period);
        } else {
            header.setPeriod(periodDTO.getCode());
        }

        // 2. Check dong / mo ky
        CheckPeriodDTO checkPeriodDTO = response.getCheckPeriodDTOMap().get(formatDate);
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

        ItemDTO itemDTO = response.getItemDTOMap().get(itemId);
        if (itemDTO == null || ObjectUtils.isEmpty(itemDTO.getId())) {
            errors.addTransaction(checkId, "item", ValidationCode.item_validate_not_found);
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            errors.addTransaction(checkId, "item", ValidationCode.item_validate_check_with_stock);
            return;
        }
        transaction.setItemCode(itemDTO.getCode());
        transaction.setPricingMethod(itemDTO.getPricingMethod());
        transaction.setUnitBase(itemDTO.getUnit());

        // Don vi tinh
        Set<String> units = new HashSet<>();
        units.add(itemDTO.getUnit());

        List<ItemExchangeDTO> exchanges = itemDTO.getExchanges();
        if (ObjectUtils.isNotEmpty(exchanges)) {
            exchanges.forEach(e -> {
                units.add(e.getFromUnit());
                units.add(e.getToUnit());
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
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            // Luu du lieu Giao dich
            savePrimaryRecords(connection, context, response);

            // Luu du lieu Ton kho
            // itemWarehouseCustomRepo.processSaveAll(connection, context, itemWarehouseDTOs);

            // Luu du lieu Phieu
            invHeaderCustomRepo.processSaveAll(connection, context, headers);

            // Luu du lieu khac
            saveBatchOtherAll(connection, context, response);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", AbstractImportHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        // Luu InvHeader
        invHeaderRepo.updateTotalAmount(context.getCompanyId(), response.getHeaderIds());
    }

    protected void savePrimaryRecords(
            Connection connection, RequestContext context, RefTransactionResponse response
    ) {
        List<InvTransactionDTO> records = new ArrayList<>(response.getInvTransactionDTOMap().values());
        invTransactionCustomRepo.processSaveAll(connection, context, records);
    }

    protected abstract void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response);

}
