package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
import java.util.stream.Collectors;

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
    protected WarehouseLocationService warehouseLocationService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected SiteService siteService;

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
        resolveIdsFromCodes(context, headers);

        // 1. Lay du lieu
        IdCollector idCollector = collectAllIds(headers);

        // 2. Query song song
        RefTransactionResponse response = loadReferences(context, idCollector);

        // 3. Bo sung lay du lieu mo rong (ItemWarehouse, LotTransaction,...)
        enrichReferences(context, headers, idCollector, response);

        return response;
    }

    protected void resolveIdsFromCodes(RequestContext context, List<InvHeaderDTO> headers) {
        if (ObjectUtils.isEmpty(headers)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (InvHeaderDTO header : headers) {
            if (ObjectUtils.isNotEmpty(header.getTransactions())) {
                for (InvTransactionDTO transaction : header.getTransactions()) {
                    if (ObjectUtils.isNotEmpty(transaction.getItemCode())) itemCodes.add(transaction.getItemCode());
                    if (ObjectUtils.isNotEmpty(transaction.getSiteCode())) siteCodes.add(transaction.getSiteCode());
                    if (ObjectUtils.isNotEmpty(transaction.getWarehouseCode()))
                        warehouseCodes.add(transaction.getWarehouseCode());
                    if (ObjectUtils.isNotEmpty(transaction.getLocationCode()))
                        locationCodes.add(transaction.getLocationCode());
                    if (ObjectUtils.isNotEmpty(transaction.getLotCode())) lotCodes.add(transaction.getLotCode());
                }
            }
        }

        Map<String, SiteDTO> siteMap = ObjectUtils.isNotEmpty(itemCodes)
                ? siteClient.getMapByCodes(context, siteCodes)
                : new HashMap<>();

        Map<String, ItemDTO> itemMap = ObjectUtils.isNotEmpty(itemCodes)
                ? itemClient.getMapByCodes(context, itemCodes)
                : new HashMap<>();

        Map<String, WarehouseDTO> warehouseMap = ObjectUtils.isNotEmpty(warehouseCodes)
                ? warehouseClient.getMapByCodes(context, warehouseCodes)
                : new HashMap<>();

        Map<String, WarehouseLocationDTO> locationMap = ObjectUtils.isNotEmpty(locationCodes)
                ? warehouseLocationService.getByCodes(context, locationCodes)
                : new HashMap<>();

        Map<String, LotMaster> lotMap = ObjectUtils.isNotEmpty(lotCodes)
                ? lotService.findByCodes(context, lotCodes)
                .collect(Collectors.toMap(LotMaster::getCode, Function.identity(), (e, r) -> e))
                : new HashMap<>();

        for (InvHeaderDTO header : headers) {
            if (ObjectUtils.isNotEmpty(header.getTransactions())) {
                for (InvTransactionDTO transaction : header.getTransactions()) {
                    ItemDTO item = itemMap.get(transaction.getItemCode());
                    if (item != null) transaction.setItemCode(item.getCode());

                    SiteDTO site = siteMap.get(transaction.getSiteCode());
                    if (site != null) transaction.setSiteCode(site.getCode());

                    WarehouseDTO warehouse = warehouseMap.get(transaction.getWarehouseCode());
                    if (warehouse != null) transaction.setWarehouseCode(warehouse.getCode());

                    WarehouseLocationDTO location = locationMap.get(transaction.getLocationCode());
                    if (location != null) transaction.setLocationCode(location.getCode());

                    LotMaster lot = lotMap.get(transaction.getLotCode());
                    if (lot != null) transaction.setLotCode(lot.getCode());
                }
            }
        }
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

            // Xu ly transactions
            for (InvTransactionDTO transaction : header.getTransactions()) {
                // Build du lieu Transaction
                initTransaction(context, header, transaction);

                // Validate transaction
                validateTransaction(header, transaction, response, errors);
                if (errors.getTransactions().containsKey(transaction.getCheckId())) {
                    continue;
                }

                // Xu ly nghiep vu Giao dich
                processBusinessTransaction(context, header, transaction, response, errors);

                // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
                response.getInvTransactionDTOMap().put(transaction.getId(), transaction);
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

    protected abstract void processBusinessTransaction(
            RequestContext context,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            RefTransactionResponse response,
            ImportErrors errors
    );

    private IdCollector collectAllIds(List<InvHeaderDTO> headers) {
        IdCollector idCollector = new IdCollector();

        List<CompletableFuture<Void>> tasks = headers.stream()
                .map(header -> CompletableFuture.runAsync(() -> {
                    header.setCheckId(header.getId());
                    idCollector.addTransCode(header.getTransCode());
                    idCollector.addDate(header.getTransDate());

                    for (InvTransactionDTO transaction : header.getTransactions()) {
                        idCollector.addLocationCode(transaction.getLocationCode());
                        idCollector.addItemCode(transaction.getItemCode());
                        idCollector.addWarehouseCode(transaction.getWarehouseCode());
                        idCollector.addSiteCode(transaction.getSiteCode());
                        idCollector.addRefCode(transaction.getRefCode());
                    }
                }, CPU_POOL))
                .toList();

        CompletableFuture.allOf(
                tasks.toArray(new CompletableFuture[0])
        ).join();

        return idCollector;
    }

    // Lay du lieu dung chung trong DB song song
    protected RefTransactionResponse loadReferences(
            RequestContext context,
            IdCollector idCollector
    ) {
        RefTransactionResponse response = new RefTransactionResponse();

        try {
            // Lay danh sach du lieu Unit Info
            CompletableFuture<UnitInfo> unitInfoF =
                    CompletableFuture.supplyAsync(
                            () -> unitSharedService.getUnitBaseInfo(context.getCompanyId()),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Unit Info: ", e);
                        return new UnitInfo();
                    });

            // Lay danh sach du lieu Ky ngan sach
            CompletableFuture<Map<String, PeriodDTO>> periodF =
                    CompletableFuture.supplyAsync(
                            () -> executeErpMdService.getPeriodByMap(context, idCollector.getDates()),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Period: ", e);
                        return Map.of();
                    });

            // Lay danh sach du lieu check Dong mo Ky ngan sach
            CompletableFuture<Map<String, CheckPeriodDTO>> checkPeriodF =
                    CompletableFuture.supplyAsync(
                            () -> executeErpMdService.getCheckPeriodByMap(
                                    context, ApplicationConstants.MODULE_ID.INV.name(), idCollector.getDates()
                            ),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Check Period: ", e);
                        return Map.of();
                    });

            // Lay danh sach du lieu Loai giao dich
            CompletableFuture<Map<String, TransactionTypeDTO>> transactionTypeF =
                    CompletableFuture.supplyAsync(
                            () -> supportService.getTransactionTypeMap(context, idCollector.getTransCodes()),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Transaction Type: ", e);
                        return Map.of();
                    });

            // Lay danh sach du lieu Item
            Set<String> filterItemCodes = idCollector.getItemCodes();
            CompletableFuture<Map<String, ItemDTO>> itemF =
                    CompletableFuture.supplyAsync(
                            () -> itemClient.getMapByCodes(context, filterItemCodes),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Item: ", e);
                        return Map.of();
                    });

            // Lay danh sach du lieu Site
            CompletableFuture<Map<String, SiteDTO>> siteF =
                    CompletableFuture.supplyAsync(
                            () -> siteService.getByCodes(context, idCollector.getSiteCodes()).stream()
                                    .collect(Collectors.toMap(SiteDTO::getCode, Function.identity(), (a, b) -> a)),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Site: ", e);
                        return Map.of();
                    });

            // Lay du lieu Item Warehouse
            CompletableFuture<Map<String, WarehouseDTO>> warehouseF =
                    ObjectUtils.isNotEmpty(idCollector.getSiteCodes())
                            ? CompletableFuture.supplyAsync(
                            () -> warehouseService.getByCodes(context, idCollector.getWarehouseCodes()).stream()
                                    .collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity(), (a, b) -> a)),
                            IO_POOL
                    ).exceptionally(e -> {
                        log.error("---> Error fetching Warehouse: ", e);
                        return Map.of();
                    })
                            : CompletableFuture.completedFuture(Map.of());

            // Cho tat ca
            CompletableFuture.allOf(unitInfoF, periodF, checkPeriodF, transactionTypeF, itemF, siteF, warehouseF).join();

            // Result
            response.setUnitInfo(unitInfoF.join());
            response.setPeriodDTOMap(periodF.join());
            response.setCheckPeriodDTOMap(checkPeriodF.join());
            response.setTransactionTypeDTOMap(transactionTypeF.join());
            response.setItemDTOMap(itemF.join());
            response.setSiteDTOMap(siteF.join());
            response.setWarehouseDTOMap(warehouseF.join());

            // Cau hinh theo Hang hoa hoac Nha may
            response.setCompany(configService.isCompany(context));

            return response;
        } catch (CompletionException e) {
            throw new BusinessException("---> Failed to load reference data", e.getCause());
        }
    }

    protected void enrichReferences(
            RequestContext context,
            List<InvHeaderDTO> headers,
            IdCollector idCollector,
            RefTransactionResponse response
    ) {
        // Mac dinh trong, child override khi can
    }

    private void validateHeader(
            InvHeaderDTO header,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        // Gan TransType
        TransactionTypeDTO transactionTypeDTO = response.getTransactionTypeDTOMap().get(header.getTransCode());
        header.setTransType(transactionTypeDTO.getType());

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

        Long checkId = header.getId();
        String transCode = header.getTransCode();
        Instant documentDate = header.getDocumentDate();
        String currency = header.getCurrency();
        String invoiceNo = header.getInvoiceNo();

        if (ObjectUtils.isEmpty(transCode)) {
            errors.addHeader(checkId, "transCode", ValidationCode.inv_header_validate_required_trans_code);
            return;
        }

        if (ObjectUtils.isEmpty(transCode)) {
            errors.addHeader(checkId, "transCode", ValidationCode.inv_header_validate_required_trans_code);
            return;
        }

        // String transactionType = transCode.split(ApplicationConstants.Symbol.HYPHEN.getValue())[0];

        /*if (TransactionType.GI.name().equals(transactionType)
                || TransactionType.GR.name().equals(transactionType)) {
        }*/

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
        }
        if (ObjectUtils.isEmpty(transaction.getSiteCode())) {
            errors.addTransaction(checkId, "site", ValidationCode.inv_header_validate_required_site_code);
        }
        // Kiem tra site
        if (!response.getSiteDTOMap().containsKey(transaction.getSiteCode())) {
            errors.addHeader(checkId, "site", ValidationCode.inv_header_validate_not_found_site);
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

        String warehouseId = null;
        if (ObjectUtils.isEmpty(locationId)) {
            errors.addTransaction(checkId, "location", ValidationCode.warehouse_location_validate_required);
        } else {
            WarehouseLocationDTO location = response.getWarehouseLocationDTOMap().get(locationId);
            if (ObjectUtils.isNotEmpty(location)) {
                warehouseId = location.getWarehouseCode();
                if (Boolean.FALSE.equals(location.getIsLeaf())) {
                    errors.addTransaction(checkId, "location", ValidationCode.warehouse_location_validate_invalid_leaf);
                }
            } else {
                WarehouseDTO warehouse = response.getWarehouseDTOMap().get(locationId);
                if (warehouse != null && ObjectUtils.isNotEmpty(warehouse.getCode())) {
                    warehouseId = warehouse.getCode();
                    transaction.setLocationCode(warehouseId);
                } else {
                    errors.addTransaction(checkId, "location", ValidationCode.warehouse_validate_not_found);
                }
            }
            transaction.setWarehouseCode(warehouseId);
        }
        if (ObjectUtils.isNotEmpty(warehouseId)) {
            WarehouseDTO warehouseDTO = response.getWarehouseDTOMap().get(warehouseId);
            if (ObjectUtils.isEmpty(warehouseDTO)) {
                errors.addTransaction(checkId, "warehouse", ValidationCode.transaction_validate_not_found_warehouse);
            } else {
                String configWarehouse = warehouseDTO.getMaxLocationType();
                if (ObjectUtils.isNotEmpty(configWarehouse)) {
                    boolean isSameLocation = Objects.equals(locationId, warehouseId);
                    String targetType = "";
                    if (isSameLocation) {
                        targetType = warehouseDTO.getType();
                    } else {
                        WarehouseLocationDTO locationDTO = response.getWarehouseLocationDTOMap().get(locationId);
                        if (locationDTO != null) {
                            targetType = locationDTO.getType();
                        }
                    }

                    String field = isSameLocation ? "warehouse" : "location";

                    if (!configWarehouse.equalsIgnoreCase(targetType)) {
                        errors.getTransactions()
                                .computeIfAbsent(checkId, k -> new ArrayList<>())
                                .add(InfoMessageDTO.builder()
                                        .field(field)
                                        .message(com.xdp.lib.utils.MessageContext.getMessage(
                                                ValidationCode.warehouse_validate_invalid_type_site_used.getMsg(),
                                                new Object[]{configWarehouse}
                                        ))
                                        .build());
                    }
                }
            }
        }
    }

    protected void saveBatchAll(RequestContext context, List<InvHeaderDTO> headers, RefTransactionResponse response) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(response.getInvTransactionDTOMap().values());
        // List<ItemWarehouseDTO> itemWarehouseDTOs = new ArrayList<>(response.getItemWarehouseDTOMap().values());

        //
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            // Luu du lieu Giao dich
            invTransactionCustomRepo.processSaveAll(connection, context, invTransactionDTOs);

            // Luu du lieu Ton kho
            // itemWarehouseCustomRepo.processSaveAll(connection, context, itemWarehouseDTOs);

            // Luu du lieu Tai khoan
            invAccountingCustomRepo.processSaveAll(connection, context, response.getInvAccountingDTOs());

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

    protected abstract void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response);

}
