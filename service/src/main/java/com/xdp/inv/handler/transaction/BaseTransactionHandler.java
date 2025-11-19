package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import jakarta.annotation.PreDestroy;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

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
    protected SupportService supportService;

    protected final DataSource dataSource;

    @Autowired
    protected BaseTransactionHandler(TenantManager tenantManager) {
        this.dataSource = tenantManager.getCurrentDataSource();
    }

    protected Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    // Thread pool chung IO-bound
    protected static final ExecutorService IO_POOL = new ThreadPoolExecutor(
            Math.max(4, Runtime.getRuntime().availableProcessors() / 2),
            Math.max(8, Runtime.getRuntime().availableProcessors()),
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(20000),
            new ThreadPoolExecutor.CallerRunsPolicy()
    );

    // Thread pool chung CPU-bound
    protected static final ExecutorService CPU_POOL = Executors.newWorkStealingPool(
            Math.max(4, Runtime.getRuntime().availableProcessors())
    );

    @PreDestroy
    public void shutdownPools() {
        log.info("---> Shutting down common thread pools");
        IO_POOL.shutdown();
        CPU_POOL.shutdown();
    }

    public abstract List<String> getTypes();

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
        try {
            CompletableFuture<Map<Long, ItemDTO>> itemF =
                    CompletableFuture.supplyAsync(() -> {
                        return itemClient.getByIds(context, idCollector.getItemIds()).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item));
                    }, IO_POOL).exceptionally(ex -> {
                        // Log the exception for debugging
                        log.error("Error fetching items: " + ex.getMessage());
                        // Return a default value (e.g., an empty Map) on failure
                        return new HashMap<>();
                    });

            CompletableFuture<Map<Long, WarehouseDTO>> warehouseF =
                    CompletableFuture.supplyAsync(() -> warehouseService.getMapDTOByIds(context, idCollector.getWarehouseIds()), IO_POOL).exceptionally(ex -> {
                        // Log the exception for debugging
                        log.error("Error fetching warehouse : " + ex.getMessage());
                        // Return a default value (e.g., an empty Map) on failure
                        return new HashMap<>();
                    });;

            CompletableFuture<Map<Long, InvTransactionDTO>> invTransactionF =
                    CompletableFuture.supplyAsync(() -> invTransactionService.getMapDTOByIds(context, invHeader.getId(), deleteIds), IO_POOL).exceptionally(ex -> {
                        // Log the exception for debugging
                        log.error("Error fetching invTransaction : " + ex.getMessage());
                        // Return a default value (e.g., an empty Map) on failure
                        return new HashMap<>();
                    });;;

            CompletableFuture.allOf(itemF, warehouseF, invTransactionF)
                    .orTimeout(30, TimeUnit.SECONDS)
                    .exceptionally(e -> {
                        log.error("---> Timeout loading reference data: {}", e.getMessage());
                        return null;
                    })
                    .join();

            return RefTransactionResponse.builder()
                    .itemDTOMap(itemF.join())
                    .warehouseDTOMap(warehouseF.join())
                    .invTransactionDTOMap(new ConcurrentHashMap<>(invTransactionF.join()))
                    .build();
        } catch (CompletionException ex) {
            throw new BusinessException("---> Failed to load reference data: " + ex.getCause().getMessage());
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
        System.out.println("---> BaseTransactionHandler.persistAll()");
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