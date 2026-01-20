package com.xdp.inv.handler.transaction;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import jakarta.annotation.PreDestroy;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;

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
    protected ItemSiteService itemSiteService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected ItemClient itemClient;

    @Autowired
    protected WarehouseService warehouseService;

    @Autowired
    protected InvTransactionService invTransactionService;

    @Autowired
    protected LotTransactionService lotTransactionService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ConfigService configService;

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
        log.info("---> Shutting down common thread pools");
        IO_POOL.shutdown();
        CPU_POOL.shutdown();
    }

    public abstract List<String> getTypes();

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> BaseTransactionHandler.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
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

        // 1, Gom danh sach ID (itemId, warehouseId, siteId...)
        IdCollector idCollector = collectAllIds(records);

        // 2, Load du lieu tham chieu tu nhieu nguon (Song song)
        RefTransactionResponse refResponse = loadReferences(context, invHeader, idCollector, deleteIds);

        // 3.1, Bo sung lay du lieu mo rong (ItemWarehouse, LotTransaction,...)
        enrichReferences(context, invHeader, idCollector, refResponse, records);

        // 3.2, Bo sung lay du lieu mo rong (ItemWarehouse, LotTransaction,...)
        enrichReferences(context, showError, invHeader, idCollector, refResponse, records, infoMessages);

        // 4, Goi handler nghiep vu tuong ung
        BusinessHandler<H> handler = getBusinessHandler();

        // 5, Neu có xoa thi xu ly Xoa
        if (ObjectUtils.isNotEmpty(deleteIds)) {
            handler.processDelete(context, invHeader, deleteIds, refResponse, infoMessages);
        }

        // 6, Xu ly nghiep vu (validate, tinh toan, cap nhap refResponse)
        handler.processBusiness(context, invHeader, request, refResponse, infoMessages);

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        // 7, Luu batch toan bo du lieu
        persistAll(context, invHeader, refResponse, deleteIds);

        return infoMessages;
    }

    // Gom du lieu IDs
    protected IdCollector collectAllIds(List<H> records) {
        if (ObjectUtils.isEmpty(records)) {
            return new IdCollector();
        }

        IdCollector idCollector = new IdCollector();
        records.parallelStream().forEach(record -> {
            idCollector.addRecordId(record.getId());
            idCollector.addItemId(record.getItemId());
            idCollector.addWarehouseId(record.getWarehouseId());
            idCollector.addSiteId(record.getSiteId());
            idCollector.addRefCode(record.getRefCode());
        });
        return idCollector;
    }

    // Lay du lieu dung chung trong DB song song
    protected RefTransactionResponse loadReferences(RequestContext context, InvHeader invHeader, IdCollector idCollector, Set<Long> deleteIds) {
        RefTransactionResponse response = new RefTransactionResponse();
        /*try {
            Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByIds(context, idCollector.getItemIds());
            response.setItemDTOMap(itemDTOMap);
        } catch (Exception e) {
            log.error("---> Error Load Item: {}", e.getMessage(), e);
            throw new BusinessException(e.getMessage());
        }*/
        try {
            // Luu y: Tim kiem xong du lieu itemIds se bi xoa di ---> Vi the khong mang itemIds di tim kiem cai khac duoc
            Set<Long> filterItemIds = new HashSet<>(idCollector.getItemIds());
            CompletableFuture<Map<Long, ItemDTO>> itemF =
                    CompletableFuture.supplyAsync(() -> itemClient.getMapByIds(context, filterItemIds), IO_POOL)
                            .exceptionally(e -> {
                                log.error("---> Error fetching Item: " + e.getMessage());
                                return new HashMap<>();
                            });

            CompletableFuture<Map<Long, WarehouseDTO>> warehouseF =
                    CompletableFuture.supplyAsync(() -> warehouseService.getMapDTOByIds(context, idCollector.getWarehouseIds()), IO_POOL)
                            .exceptionally(e -> {
                                log.error("---> Error fetching Warehouse: " + e.getMessage());
                                return new HashMap<>();
                            });

            CompletableFuture<Map<Long, InvTransactionDTO>> invTransactionF =
                    CompletableFuture.supplyAsync(() -> invTransactionService.getMapDTOByIds(context, idCollector.getRecordIds(), deleteIds), IO_POOL)
                            .exceptionally(e -> {
                                log.error("---> Error fetching Inv Transaction : " + e.getMessage());
                                return new HashMap<>();
                            });

            CompletableFuture.allOf(itemF, warehouseF, invTransactionF)
                    .orTimeout(30, TimeUnit.SECONDS)
                    .exceptionally(e -> {
                        log.error("---> Timeout loading reference data: {}", e.getMessage());
                        return null;
                    })
                    .join();

            response.setItemDTOMap(itemF.join());
            response.setWarehouseDTOMap(warehouseF.join());
            response.setInvTransactionDTOMap(new ConcurrentHashMap<>(invTransactionF.join()));

            // Cau hinh theo Hang hoa hoac Nha may
            response.setCompany(configService.isCompany(context));

            return response;
        } catch (CompletionException e) {
            throw new BusinessException("---> Failed to load reference data: " + e.getCause().getMessage());
        }
    }

    // Cho phep handler con override them ref (VD: GI can load itemWarehouse, itemSite...)
    protected void enrichReferences(
            RequestContext context,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<H> records
    ) {
        // Mac dinh trong, child override khi can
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
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_transaction,
                Map.of("INV_HEADER", entity.getCode())
        );
    }

    protected Double convertAndValidateQuantity(
            InvTransactionDTO transaction,
            ItemDTO itemDTO,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(itemDTO)) {
            itemDTO = new ItemDTO();
        }

        Double baseQuantity = transaction.getQuantity();
        if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
            Map<String, Double> exchangeMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), baseQuantity);
            baseQuantity = exchangeMap.get(itemDTO.getUnit());
            if (baseQuantity == null || baseQuantity == 0) {
                handleInfoMessages(
                        showError, infoMessages, transaction.getId(), "quantity",
                        ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange
                );
                return null;
            }
        }
        return baseQuantity;
    }

    public static double convertToBaseQuantity(ItemDTO itemDTO, String unit, double quantity) {
        if (ObjectUtils.isEmpty(itemDTO) || ObjectUtils.isEmpty(itemDTO.getId()) || quantity <= 0) return 0.0;
        return UnitConverter.convertAll(itemDTO, unit, quantity)
                .getOrDefault(itemDTO.getUnit(), 0.0);
    }

}