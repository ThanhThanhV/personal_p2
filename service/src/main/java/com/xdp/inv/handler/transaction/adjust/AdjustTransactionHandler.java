package com.xdp.inv.handler.transaction.adjust;

import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotTransactionService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.LotAvailableResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AdjustTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    final InvHeaderCustomRepo invHeaderCustomRepo;
    final LotTransactionCustomRepo lotTransactionCustomRepo;
    final InvTransactionRepo invTransactionRepo;
    final InvTransactionCustomRepo invTransactionCustomRepo;
    final LotMasterRepo lotMasterRepo;

    final LotTransactionService lotTransactionService;
    final ItemWarehouseService itemWarehouseService;
    final ItemSiteService itemSiteService;
    final WarehouseService warehouseService;
    final DataSource dataSource;

    protected AdjustTransactionHandler(
            TenantManager tenantManager,
            InvHeaderCustomRepo invHeaderCustomRepo,
            LotTransactionCustomRepo lotTransactionCustomRepo,
            InvTransactionRepo invTransactionRepo,
            InvTransactionCustomRepo invTransactionCustomRepo,
            LotMasterRepo lotMasterRepo,
            LotTransactionService lotTransactionService,
            ItemWarehouseService itemWarehouseService,
            ItemSiteService itemSiteService,
            WarehouseService warehouseService,
            DataSource dataSource
    ) {
        super(tenantManager);
        this.invHeaderCustomRepo = invHeaderCustomRepo;
        this.lotTransactionCustomRepo = lotTransactionCustomRepo;
        this.invTransactionRepo = invTransactionRepo;
        this.invTransactionCustomRepo = invTransactionCustomRepo;
        this.lotMasterRepo = lotMasterRepo;
        this.lotTransactionService = lotTransactionService;
        this.itemWarehouseService = itemWarehouseService;
        this.itemSiteService = itemSiteService;
        this.warehouseService = warehouseService;
        this.dataSource = dataSource;
    }

    protected AdjustTransactionBusiness getBusiness() {
        return StaticContextAccessor.getBean(AdjustTransactionBusiness.class);
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return getBusiness();
    }

    @Override
    public List<String> getTypes() {
        return List.of("ADJ");
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            boolean showError,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<InvTransactionDTO> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(records)) return;

        Set<Long> siteIds = Set.of(invHeader.getSiteId());
        Set<Long> itemIds = idCollector.getItemIds();
        Set<Long> warehouseIds = idCollector.getWarehouseIds();
        Set<Long> invTransactionIds = ConcurrentHashMap.newKeySet();
        Set<Long> lotIds = ConcurrentHashMap.newKeySet();

        // Gan ID, collect lot IDs
        records.parallelStream().forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0) invTransactionIds.add(id);
            else dto.setId(newId);

            if (ObjectUtils.isNotEmpty(dto.getLotMasterDTOs())) {
                dto.getLotMasterDTOs().stream()
                        .map(LotMasterDTO::getId)
                        .filter(ObjectUtils::isNotEmpty)
                        .forEach(lotIds::add);
            }
        });

        if (lotIds.isEmpty()) lotIds.add(-1L);

        // Load LotMasterDTOs và map
        List<LotMasterDTO> lotMasterDTOs = new CopyOnWriteArrayList<>();
        Map<Long, LotMasterDTO> lotMasterMap = lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, 1)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getId,
                        Function.identity(),
                        (a, b) -> a
                ));
        refResponse.setLotMasterDTOs(lotMasterDTOs);
        refResponse.setLotMasterDTOMap(lotMasterMap);

        // Load ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);
        refResponse.setItemWarehouseDTOMap(new ConcurrentHashMap<>(itemWarehouseMap));

        // Load ItemSite
        Map<String, ItemSiteDTO> itemSiteMap =
                itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);
        refResponse.setItemSiteDTOMap(new ConcurrentHashMap<>(itemSiteMap));

        // Load Lot Available
        LotAvailableResponse lotAvailableResponse = lotTransactionService.getAvailableByMap(context, invTransactionIds);
        refResponse.setLotAvailableByMap(lotAvailableResponse.getLotAvailableByMap());
        refResponse.setLotAvailableKeyByMap(lotAvailableResponse.getLotAvailableKeyByMap());

        // Load Warehouse
        Map<Long, WarehouseDTO> warehouseDTOMap = warehouseService.getMapDTOByIds(context, warehouseIds);
        refResponse.setWarehouseDTOMap(warehouseDTOMap);
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse, Set<Long> deleteIds) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(refResponse.getInvTransactionDTOMap().values());
        List<LotTransactionDTO> lotTransactionDTOs = new ArrayList<>(refResponse.getLotTransactionDTOMap().values());
        List<ItemWarehouseDTO> itemWarehouseDTOs = new ArrayList<>(refResponse.getItemWarehouseDTOMap().values());

        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            if (ObjectUtils.isNotEmpty(deleteIds)) {
                invTransactionCustomRepo.deleteByIds(connection, context, deleteIds);
            }

            refResponse.getDeleteTransactionIds().addAll(deleteIds);
            if (ObjectUtils.isNotEmpty(refResponse.getDeleteTransactionIds())) {
                lotTransactionCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
                invAccountingCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
            }

            // Luu du lieu Account
            if (ObjectUtils.isNotEmpty(refResponse.getInvAccountingDTOs())) {
                invAccountingCustomRepo.processSaveAll(connection, context, refResponse.getInvAccountingDTOs());
            }

            if (ObjectUtils.isNotEmpty(invTransactionDTOs)) {
                CommonUtils.saveBatch(
                        "InvTransactionDTO",
                        invTransactionDTOs.size(),
                        c -> invTransactionCustomRepo.processSaveAll(c, context, invTransactionDTOs),
                        connection,
                        context
                );
            }

            if (ObjectUtils.isNotEmpty(lotTransactionDTOs)) {
                CommonUtils.saveBatch(
                        "LotTransactionDTO",
                        lotTransactionDTOs.size(),
                        c -> lotTransactionCustomRepo.processSaveAll(c, context, lotTransactionDTOs),
                        connection,
                        context
                );
            }

            if (ObjectUtils.isNotEmpty(itemWarehouseDTOs)) {
                CommonUtils.saveBatch(
                        "ItemWarehouseDTO",
                        itemWarehouseDTOs.size(),
                        c -> itemWarehouseCustomRepo.processSaveAll(c, context, itemWarehouseDTOs),
                        connection,
                        context
                );
            }

            // Tinh tong
            TransactionTotalDTO totalDTO = calculateTotals(invHeader, invTransactionDTOs);
            invHeader.setTotalAmount(totalDTO.getTotalAmount().doubleValue());
            // Luu InvHeader
            invHeaderCustomRepo.updateAmount(connection, context, invHeader);

            // Xu ly subclass thuc hien them custom save logic
            postPersist(context, connection, refResponse);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", this.getClass().getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Cho subclass override neu can xu ly them sau khi batch xong.
     */
    protected void postPersist(RequestContext context, Connection connection, RefTransactionResponse refResponse) throws Exception {
        // Default: Khong lam gi
    }

    protected void enrichOtherReferences(
            RequestContext context,
            boolean showError,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<InvTransactionDTO> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Mac dinh trong, child override khi can
    }

}
