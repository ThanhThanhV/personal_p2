package com.xdp.inv.handler.transaction;

import com.xdp.inv.cache.ItemCacheService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import jakarta.annotation.PreDestroy;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

@Slf4j
public abstract class BaseTransactionHandler<H extends BaseTransactionDTO> {

    @Autowired
    protected ItemCacheService itemCacheService;

    @Autowired
    protected WarehouseService warehouseService;

    @Autowired
    protected InvTransactionService invTransactionService;

    @Autowired
    protected SupportService supportService;

    // Thread pool dung chung, co gioi han hang doi (toi uu cho batch lon)
    private final ExecutorService loaderPool = new ThreadPoolExecutor(
            Math.max(4, Runtime.getRuntime().availableProcessors()),
            Math.max(8, Runtime.getRuntime().availableProcessors() * 2),
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(10000),
            new ThreadPoolExecutor.CallerRunsPolicy()
    );

    @PreDestroy
    public void shutdownPools() {
        loaderPool.shutdown();
    }

    // entry point
    public Map<Long, List<InfoMessageDTO>> processSave(
            RequestContext context,
            InvHeader invHeader,
            TransactionRequest<H> request
    ) {
        List<H> records = request.getTransactions();
        boolean showError = request.isShowError();

        Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();
        if (ObjectUtils.isEmpty(records)) return infoMessages;

        // 1, Gom danh sach ID (itemId, warehouseId, siteId...)
        IdCollector ids = collectAllIds(records);

        // 2, Load du lieu tham chieu tu nhieu nguon (Song song)
        RefTransactionResponse refResponse = loadReferences(context, ids);

        // 3, Bo sung lay du lieu mo rong (ItemWarehouse, LotTransaction,...)
        enrichReferences(context, ids, refResponse, records);

        // 4, Goi handler nghiep vu tuong ung
        BusinessHandler<H> handler = getBusinessHandler();

        // 5, Validate va xu ly song song trong handler
        BusinessTransactionResponse response = handler.processBusiness(context, invHeader, records, refResponse, showError, infoMessages);

        // 6, Luu batch toan bo du lieu
        persistAll(context, response);

        return infoMessages;
    }

    // Gom du lieu IDs
    protected IdCollector collectAllIds(List<H> records) {
        IdCollector ids = new IdCollector();
        for (H record : records) {
            ids.addRecordId(record.getId());
            ids.addItemId(record.getItemId());
            ids.addWarehouseId(record.getWarehouseId());
            ids.addSiteId(record.getSiteId());
        }
        return ids;
    }

    // Lay du lieu dung chung trong DB song song
    protected RefTransactionResponse loadReferences(RequestContext context, IdCollector ids) {
        try {
            CompletableFuture<Map<Long, ItemDTO>> itemF = CompletableFuture.supplyAsync(() -> itemCacheService.getMapDTOByIds(context, ids.getItemIds()), loaderPool);
            CompletableFuture<Map<Long, WarehouseDTO>> warehouseF = CompletableFuture.supplyAsync(() -> warehouseService.getMapDTOByIds(context, ids.getWarehouseIds()), loaderPool);
            CompletableFuture<Map<Long, InvTransactionDTO>> existingF = CompletableFuture.supplyAsync(() -> invTransactionService.getMapDTOByIds(context, ids.getRecordIds()), loaderPool);

            CompletableFuture.allOf(itemF, warehouseF, existingF).join();

            return RefTransactionResponse.builder()
                    .itemDTOMap(itemF.join())
                    .warehouseDTOMap(warehouseF.join())
                    .existTransactionDTOMap(existingF.join())
                    .build();
        } catch (CompletionException ex) {
            throw new BusinessException("Failed to load reference data: " + ex.getCause().getMessage());
        }
    }

    // Cho phep handler con override them ref (VD: GI can load itemWarehouse, itemSite...)
    protected void enrichReferences(RequestContext context, IdCollector ids, RefTransactionResponse refResponse, List<H> records) {
        // Mac dinh trong, child override khi can
    }

    // Child provides BusinessHandler implementation
    protected abstract BusinessHandler<H> getBusinessHandler();

    // Luu du lieu theo batch
    @Transactional
    protected void persistAll(RequestContext context, BusinessTransactionResponse response) {

    }

    protected String generateCode(RequestContext context, InvHeader entity) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_transaction,
                Map.of("INV_HEADER", entity.getCode())
        );
    }

}