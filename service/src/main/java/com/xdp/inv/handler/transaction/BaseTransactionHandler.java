package com.xdp.inv.handler.transaction;

import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.inv.service.support.MdUnitConverter;
import jakarta.annotation.PreDestroy;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class BaseTransactionHandler<H extends BaseTransactionDTO> {

    @Autowired
    protected InvTransactionRepo invTransactionRepo;

    @Autowired
    protected LotTransactionRepo lotTransactionRepo;

    @Autowired
    protected InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    protected InvAccountingCustomRepo invAccountingCustomRepo;

    @Autowired
    protected LotTransactionCustomRepo lotTransactionCustomRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected InvHeaderCustomRepo invHeaderCustomRepo;

    @Autowired
    protected LotMasterRepo lotMasterRepo;

    @Autowired
    protected LotService lotService;

    @Autowired
    protected ItemSiteService itemSiteService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;


    @Autowired
    protected MdInventoryCatalog mdCatalog;

    @Autowired
    protected InvTransactionService invTransactionService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ConfigService configService;

    private MdItemExchangeService mdItemExchangeService;

    @Autowired
    protected AccountUsageValidator accountUsageValidator;

    @Autowired
    protected TenantManager tenantManager;

    @Autowired
    private DataSource springDataSource;

    @Autowired
    @Qualifier("ioPool")
    protected ExecutorService IO_POOL;

    @Autowired
    @Qualifier("cpuPool")
    protected ExecutorService CPU_POOL;

    @Autowired
    void configureMdItemExchangeService(MdItemExchangeService mdItemExchangeService) {
        this.mdItemExchangeService = mdItemExchangeService;
    }

    @PreDestroy
    public void shutdownPools() {
        log.info("---> Shutting down common thread pools");
        IO_POOL.shutdown();
        CPU_POOL.shutdown();
    }

    public abstract List<String> getTypes();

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

    // Entry point xu ly giao dich chung
    @Transactional
    public Map<Long, List<InfoMessageDTO>> processSave(
            RequestContext context,
            InvHeader invHeader,
            TransactionRequest<H> request
    ) {
        List<H> records = request.getTransactions();
        boolean showError = request.isShowError();
        Set<Long> deleteIds = request.getDeleteIds();

        Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();
        if (ObjectUtils.isEmpty(records) && ObjectUtils.isEmpty(deleteIds)) return infoMessages;

        // 1, Gom danh sach CODES
        IdCollector idCollector = collectAllCodes(records);

        // 2, Load du lieu tham chieu tu nhieu nguon (Song song)
        RefTransactionResponse refResponse = loadReferences(context, invHeader, idCollector, deleteIds);
        boolean isTransfer = ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(invHeader.getTransaction())
                || Optional.ofNullable(invHeader.getTransType())
                .map(String::toUpperCase)
                .map(type -> type.startsWith(ApplicationConstants.TransactionType.INV_TRN.name())
                        || type.startsWith(ApplicationConstants.TransactionType.INV_TRN.getValue()))
                .orElse(false);
        refResponse.setPostableAccountCodes(
                isTransfer
                        ? Set.of()
                        : request.getPostableAccountCodes() != null
                        ? request.getPostableAccountCodes()
                        : accountUsageValidator.loadPostableAccountCodes(
                                context, getClass().getSimpleName() + ".processSave"));

        // 3.1, Bo dung lay du lieu mo rong (ItemWarehouse, LotTransaction,...)
        enrichReferences(context, showError, invHeader, idCollector, refResponse, records, infoMessages);
        completeStorageReferences(context, idCollector, refResponse);

        // 4, Goi handler nghiep vu tuong ung
        BusinessHandler<H> handler = getBusinessHandler();
        // Business được tạo bằng new không nhận @Autowired. Truyền dependency từ handler Spring
        // trước khi validate; service chỉ dùng Item/exchanges đã nạp batch, không query từng dòng.
        if (handler instanceof AbstractBusinessHandler<?> business) {
            business.configureQuantityPolicy(mdItemExchangeService);
        }

        // 5, Neu có xoa thi xu ly Xoa
        if (ObjectUtils.isNotEmpty(deleteIds)) {
            handler.processDelete(context, invHeader, deleteIds, refResponse, infoMessages);
        }

        // StockLimitService: chuẩn bị context và nạp dữ liệu kiểm tra tồn Min/Max
        StaticContextAccessor.getBean(StockLimitService.class).prepareSave(
                context, invHeader, refResponse, idCollector.getRecordIds(), deleteIds);

        // 6, Xu ly nghiep vu (validate, tinh toan, cap nhap refResponse)
        handler.processBusiness(context, invHeader, request, refResponse, infoMessages);

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        ValidateUtils.normalizeStorageForPersistence(refResponse);

        // 7, Luu batch toan bo du lieu
        persistAll(context, invHeader, refResponse, deleteIds);
        StaticContextAccessor.getBean(StockLimitService.class).record(context, invHeader, StockLimitHistoryCustomRepo.SAVE);

        return infoMessages;
    }

    // Gom du lieu CODES
    protected IdCollector collectAllCodes(List<H> records) {
        if (ObjectUtils.isEmpty(records)) {
            return new IdCollector();
        }

        IdCollector idCollector = new IdCollector();
        records.forEach(record -> {
            idCollector.addRecordId(record.getId());
            idCollector.addItemCode(record.getItemCode());
            idCollector.addItemId(record.getItemId());
            idCollector.addWarehouseCode(record.getWarehouseCode());
            idCollector.addWarehouseId(record.getWarehouseId());
            idCollector.addSiteCode(record.getSiteCode());
            idCollector.addSiteId(record.getSiteId());
            idCollector.addLocationCode(record.getLocationCode());
            idCollector.addLocationId(record.getLocationId());
            idCollector.addLotCode(record.getLotCode());
            idCollector.addRefCode(record.getRefCode());
        });
        return idCollector;
    }

    protected RefTransactionResponse loadReferences(
            RequestContext context,
            InvHeader invHeader,
            IdCollector idCollector,
            Set<Long> deleteIds
    ) {
        log.info(
                "-----> BaseTransactionHandler.loadReferences() | recordIds(size={}), deleteIds(size={}), itemCodes(size={}), warehouseCodes(size={})",
                idCollector.getRecordIds() != null ? idCollector.getRecordIds().size() : 0,
                deleteIds != null ? deleteIds.size() : 0,
                idCollector.getItemCodes() != null ? idCollector.getItemCodes().size() : 0,
                idCollector.getWarehouseCodes() != null ? idCollector.getWarehouseCodes().size() : 0
        );

        try {
            RefTransactionResponse response = new RefTransactionResponse();
            // Du lieu Hang hoa
            response.getItemDTOMap().putAll(mdCatalog.transactionItemsByCodes(context, idCollector.getItemCodes()));
            Set<Long> itemIds = new HashSet<>(idCollector.getItemIds());
            itemIds.removeAll(response.getItemDTOByIdMap().keySet());
            response.getItemDTOByIdMap().putAll(mdCatalog.transactionItemsByIds(context, itemIds));

            // Du lieu Kho
            response.getWarehouseDTOMap().putAll(
                    mdCatalog.warehousesByCodes(context, idCollector.getWarehouseCodes()));

            // Du lieu Giao dich
            Map<Long, InvTransactionDTO> invTransactionMap = invTransactionService.getMapDTOByIds(context, idCollector.getRecordIds(), deleteIds);

            // Du lieu Site
            response.getSiteDTOMap().putAll(mdCatalog.sitesByCodes(context, idCollector.getSiteCodes()));
            response.setInvTransactionDTOMap(new ConcurrentHashMap<>(invTransactionMap));
            response.setCompany(configService.isCompany(context));

            // So payload với cả các dòng cũ không gửi lại; dòng đang sửa/xóa không chiếm khóa cũ.
            // Một cursor cho toàn phiếu, ngoài vòng xử lý dòng; không nạp để save lại các dòng không đổi.
            Set<Long> replacedIds = new HashSet<>(idCollector.getRecordIds());
            if (deleteIds != null) {
                replacedIds.addAll(deleteIds);
            }
            if (StringUtils.isBlank(invHeader.getRefCode())) {
                try (Stream<InvTransaction> rows = invTransactionRepo.findByCompanyIdAndInvHeaderId(
                        context.getCompanyId(), invHeader.getId())) {
                    rows.filter(row -> !Objects.equals(row.getStatus(), ApplicationConstants.STATUS_INACTIVE)
                                    && !replacedIds.contains(row.getId())
                                    && !Boolean.TRUE.equals(row.getIsDiscountItem())
                                    && !ValidateUtils.ItemStorageDuplicates.hasReference(
                                            row.getRefId(), row.getRefCode(), row.getRefHeaderCode()))
                            .forEach(row -> response.getItemStorageDuplicates().seed(
                                    row.getItemId(), row.getSiteId(), row.getWarehouseId(), row.getLocationId()));
                }
            }

            return response;
        } catch (CompletionException e) {
            Throwable root = e.getCause() != null ? e.getCause() : e;
            log.error("---> BaseTransactionHandler.loadReferences() ---> FAILED: ", root);
            if (root instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw e;
        }
    }

    // Cho phep handler con override them ref (VD: GI can load itemWarehouse, itemSite...)
    protected void enrichReferences(
            RequestContext context,
            boolean showError,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<H> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Mac dinh trong, child override khi can
    }

    protected void completeStorageReferences(
            RequestContext context,
            IdCollector collector,
            RefTransactionResponse response
    ) {
        Map<String, WarehouseLocationDTO> locations = response.getWarehouseLocationDTOMap();
        Set<String> locationCodes = new HashSet<>(collector.getLocationCodes());
        locationCodes.removeAll(locations.keySet());
        locations.putAll(mdCatalog.locationsByCodes(context, locationCodes));
        response.setWarehouseLocationDTOMap(locations);
        Map<Long, WarehouseLocationDTO> locationsById = response.getWarehouseLocationDTOByIdMap();
        Set<Long> locationIds = new HashSet<>(collector.getLocationIds());
        locationIds.removeAll(locationsById.keySet());
        locationsById.putAll(mdCatalog.locationsByIds(context, locationIds));

        Set<String> warehouseCodes = new HashSet<>(collector.getWarehouseCodes());
        Set<Long> warehouseIds = new HashSet<>(collector.getWarehouseIds());
        warehouseCodes.addAll(collector.getLocationCodes());
        warehouseIds.addAll(collector.getLocationIds());

        Set<String> siteCodes = new HashSet<>(collector.getSiteCodes());
        Set<Long> siteIds = new HashSet<>(collector.getSiteIds());
        for (WarehouseLocationDTO location : locationsById.values()) {
            if (ObjectUtils.isNotEmpty(location.getWarehouseCode())) warehouseCodes.add(location.getWarehouseCode());
            if (location.getWarehouseId() != null) warehouseIds.add(location.getWarehouseId());
            if (ObjectUtils.isNotEmpty(location.getSiteCode())) siteCodes.add(location.getSiteCode());
            if (location.getSiteId() != null) siteIds.add(location.getSiteId());
        }

        Map<String, WarehouseDTO> warehouses = response.getWarehouseDTOMap();
        warehouseCodes.removeAll(warehouses.keySet());
        warehouses.putAll(mdCatalog.warehousesByCodes(context, warehouseCodes));
        response.setWarehouseDTOMap(warehouses);
        Map<Long, WarehouseDTO> warehousesById = response.getWarehouseDTOByIdMap();
        warehouseIds.removeAll(warehousesById.keySet());
        warehousesById.putAll(mdCatalog.warehousesByIds(context, warehouseIds));
        for (WarehouseDTO warehouse : warehousesById.values()) {
            if (ObjectUtils.isNotEmpty(warehouse.getSiteCode())) siteCodes.add(warehouse.getSiteCode());
            if (warehouse.getSiteId() != null) siteIds.add(warehouse.getSiteId());
        }

        Map<String, SiteDTO> sites = response.getSiteDTOMap();
        siteCodes.removeAll(sites.keySet());
        sites.putAll(mdCatalog.sitesByCodes(context, siteCodes));
        response.setSiteDTOMap(sites);
        Map<Long, SiteDTO> sitesById = response.getSiteDTOByIdMap();
        siteIds.removeAll(sitesById.keySet());
        sitesById.putAll(mdCatalog.sitesByIds(context, siteIds));
    }

    // Child provides BusinessHandler implementation
    protected abstract BusinessHandler<H> getBusinessHandler();

    // Luu du lieu theo batch
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse, Set<Long> deleteIds) {
//        System.out.println("---> BaseTransactionHandler.persistAll()");
    }

    /**
     * Tinh tong chung cho 1 danh sach transaction.
     * Child handler có thể override để tính thêm các field khác.
     */
    protected TransactionTotalDTO calculateTotals(InvHeader invHeader, List<H> records) {
        TransactionTotalDTO totalDTO = new TransactionTotalDTO();

        for (H record : records) {
            if (ObjectUtils.isNotEmpty(record.getTotalAmount())) {
                totalDTO.setTotalAmount(totalDTO.getTotalAmount().add(record.getTotalAmount()));
            }
            // Hook cho child override de them logic tinh toan dac thu
            processAdditionalTotals(record, totalDTO);
        }

        return totalDTO;
    }

    /**
     * Child override neu muon tinh toan them bien khac
     */
    protected void processAdditionalTotals(H record, TransactionTotalDTO totalDTO) {
        // Mac dinh 0 lam gi
    }

    public String generateCode(RequestContext context, InvHeader entity) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_transaction,
                null,
                Map.of("INV_HEADER", entity.getCode()),
                entity.getTransDate()
        );
    }

    protected BigDecimal convertAndValidateQuantity(
            InvTransactionDTO transaction,
            ItemDTO itemDTO,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(itemDTO)) {
            itemDTO = new ItemDTO();
        }

        BigDecimal baseQuantity = MapUtils.safe(transaction.getQuantity());

        if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
            Map<String, BigDecimal> exchangeMap = MdUnitConverter.convertAll(
                    itemDTO,
                    transaction.getUnit(),
                    baseQuantity
            );

            baseQuantity = exchangeMap.get(itemDTO.getUnit());

            if (baseQuantity == null || baseQuantity.compareTo(BigDecimal.ZERO) == 0) {
                handleInfoMessages(
                        showError, infoMessages, transaction.getId(), "quantity",
                        ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange
                );
                return null;
            }
        }

        return baseQuantity;
    }

    public static BigDecimal convertToBaseQuantity(ItemDTO itemDTO,
                                                   String unit,
                                                   BigDecimal quantity) {
        if (ObjectUtils.isEmpty(itemDTO)
                || ObjectUtils.isEmpty(itemDTO.getId())
                || quantity == null
                || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }

        return MdUnitConverter.convertAll(itemDTO, unit, quantity)
                .getOrDefault(itemDTO.getUnit(), BigDecimal.ZERO);
    }

}
