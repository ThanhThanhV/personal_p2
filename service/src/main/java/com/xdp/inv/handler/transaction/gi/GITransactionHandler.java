package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.handler.transaction.gr.GRTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
@Component
public class GITransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;
    final LotMasterRepo lotMasterRepo;
    final LotTransactionRepo lotTransactionRepo;

    final ItemSiteService itemSiteService;
    final ItemWarehouseService itemWarehouseService;

    @Autowired
    public GITransactionHandler(
            TenantManager tenantManager,
            InvHeaderRepo invHeaderRepo,
            LotMasterRepo lotMasterRepo,
            LotTransactionRepo lotTransactionRepo,
            ItemSiteService itemSiteService,
            ItemWarehouseService itemWarehouseService
    ) {
        super(tenantManager);
        this.invHeaderRepo = invHeaderRepo;
        this.lotMasterRepo = lotMasterRepo;
        this.itemSiteService = itemSiteService;
        this.lotTransactionRepo = lotTransactionRepo;
        this.itemWarehouseService = itemWarehouseService;
    }

    protected String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    public List<String> getTypes() {
        return List.of("GR-*");
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<InvTransactionDTO> records
    ) {
        if (ObjectUtils.isEmpty(records)) {
            return;
        }

        Set<Long> siteIds = Set.of(invHeader.getSiteId());
        Set<Long> itemIds = idCollector.getItemIds();
        Set<Long> warehouseIds = idCollector.getWarehouseIds();
        Set<Long> invTransactionIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        // Gan du lieu va Validate
        records.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0) {
                invTransactionIds.add(id);
            } else {
                dto.setId(newId);
            }

            List<LotMasterDTO> lotMasterDTOs = dto.getLotMasterDTOs();
            if (ObjectUtils.isNotEmpty(lotMasterDTOs)) {
                Set<Long> findLotIds = lotMasterDTOs.stream()
                        .map(LotMasterDTO::getId)
                        .filter(ObjectUtils::isNotEmpty)
                        .collect(Collectors.toSet());
                if (ObjectUtils.isNotEmpty(findLotIds)) {
                    lotIds.addAll(findLotIds);
                }
            }
        });

        // Lay thong tin Lot (Mac dinh la FIFO)
        List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();
        Map<Long, LotMasterDTO> lotMasterDTOByMap = lotMasterRepo.getLotMasterDTOsBy(context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, 1)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toMap(LotMasterDTO::getId, Function.identity(), (a, b) -> a));
        // Gan gia tri
        refResponse.setLotMasterDTOMap(lotMasterDTOByMap);
        refResponse.setLotMasterDTOs(lotMasterDTOs);

        // Map du lieu voi Item Warehouse
        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap = itemWarehouseService.getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);
        refResponse.setItemWarehouseDTOMap(itemWarehouseDTOByMap);

        // Map du lieu voi Item Site
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);
        refResponse.setItemSiteDTOMap(itemSiteDTOByMap);

        // Lay thong tin So kha dung cua Lot dang Pick
        Map<Long, Double> lotAvailableByMap = lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Double) row[1]
                ));

        // Lay du lieu Warehouse
        Map<Long, WarehouseDTO> warehouseDTOByMap = warehouseService.getMapDTOByIds(context, warehouseIds);
        refResponse.setWarehouseDTOMap(warehouseDTOByMap);
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, BusinessTransactionResponse response, Set<Long> deleteIds) {
        if (ObjectUtils.isNotEmpty(deleteIds)) {
            invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
        }

        // Lay invTransactionDTOs map tu refResponse
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(response.getInvTransactionDTOMap().values());

        // Lay lotTransactionDTOs map tu refResponse
        List<LotTransactionDTO> lotTransactionDTOs = new ArrayList<>(response.getLotTransactionDTOMap().values());

        // Lay itemWarehouseDTOs map tu refResponse
        List<ItemWarehouseDTO> itemWarehouseDTOs = new ArrayList<>(response.getItemWarehouseDTOMap().values());

        // Tinh tong
        TransactionTotalDTO totalDTO = calculateTotals(invHeader, invTransactionDTOs);
        invHeader.setTotalAmount(totalDTO.getTotalAmount().doubleValue());

        // Luu InvHeader
        invHeaderRepo.save(invHeader);

        // Batch save
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            // Xu ly luu Inv Transaction
            if (ObjectUtils.isNotEmpty(invTransactionDTOs)) {
                CommonUtils.saveBatch(
                        InvTransactionDTO.class.getSimpleName(),
                        invTransactionDTOs.size(),
                        c -> invTransactionCustomRepo.processSaveAll(c, context, invTransactionDTOs),
                        connection,
                        context
                );
            }

            // Xu ly luu Lot Transaction
            if (ObjectUtils.isNotEmpty(lotTransactionDTOs)) {
                CommonUtils.saveBatch(
                        LotTransactionDTO.class.getSimpleName(),
                        lotTransactionDTOs.size(),
                        c -> lotTransactionCustomRepo.processSaveAll(c, context, lotTransactionDTOs),
                        connection,
                        context
                );
            }

            // Xu ly luu Item Warehouse
            if (ObjectUtils.isNotEmpty(itemWarehouseDTOs)) {
                CommonUtils.saveBatch(
                        ItemWarehouseDTO.class.getSimpleName(),
                        itemWarehouseDTOs.size(),
                        c -> itemWarehouseCustomRepo.processSaveAll(c, context, itemWarehouseDTOs),
                        connection,
                        context
                );
            }

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", GITransactionHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GITransactionBusiness(this);
    }

}