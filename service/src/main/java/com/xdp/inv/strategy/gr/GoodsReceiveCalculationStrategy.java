package com.xdp.inv.strategy.gr;

import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.*;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;

/**
 * GR - Goods Receive: Nhap hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua Item tren ItemSite theo pricing method (AVG, FIFO, LIFO , FEFO)
 * - Phan nay chi tinh AVG (Gia trung binh)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GoodsReceiveCalculationStrategy
        extends AbstractCalculationStrategy
        implements CalculationStrategy<InvHeaderDTO> {

    protected GoodsReceiveCalculationStrategy(TenantManager tenantManager) {
        super(tenantManager);
    }

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(
                invHeaderDTO, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        boolean isCompany = scmProperties.getCalculate().isCompany(context.getCompanyId());

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<InvTransactionDTO>> invTransactionDTOGroupByMap = new HashMap<>();
        Map<String, InvTransactionDTO> lastInvTransactionDTOByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();

        // Lay du lieu InvTransaction
        List<InvTransactionDTO> invTransactions = invTransactionRepo
                .getInvTransactionDTOsBy(context.getCompanyId(), invHeaderDTO.getId(), true)
                .toList();

        if (invTransactions.isEmpty()) {
            // return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
            return result;
        }

        for (InvTransactionDTO tranDTO : invTransactions) {
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);

            String lotCode = generateCode(context, Map.of("ITEM", tranDTO.getItemCode()));
            LotMasterDTO lotMasterDTO = InvHeaderBusiness.buildLotMasterDTO(tranDTO, lotCode);

            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                lotMasterDTO.setQuantity(baseQuantity);
                lotMasterDTO.setAvailable(baseQuantity);
                lotMasterDTO.setUnit(tranDTO.getUnitBase());
                Double amount = CommonUtils.round(tranDTO.getTotalAmount().longValue() / baseQuantity);
                lotMasterDTO.setUnitCost(amount);
                // Gan cho TransactionDTO
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
                tranDTO.setUnitCost(amount);
            }

            lotMasterDTO.setInvHeaderId(invHeaderDTO.getId());
            processLotMasters.add(lotMasterDTO);
            processLotHistories.add(InvHeaderBusiness.buildLotHistory(lotMasterDTO, invHeaderDTO,
                    ApplicationConstants.Command.INCREASE.name(), true));

            String itemSiteKey = isCompany
                    ? StringUtils.buildMultiKey(tranDTO.getUnitBase(), tranDTO.getItemId(), 0)
                    : StringUtils.buildMultiKey(tranDTO.getUnitBase(), tranDTO.getItemId(), tranDTO.getSiteId());

            // Gom group theo key
            invTransactionDTOGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastInvTransactionDTOByMap.put(itemSiteKey, tranDTO);

            // Gan LotId cho Transaction
            tranDTO.setLotId(lotMasterDTO.getId());
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = isCompany
                ? getItemSiteDTOByMap(context, itemIds)
                : getItemSiteDTOByMap(context, siteIds, itemIds);

        // Xu ly du lieu Tu LotMaster
        processLotMasters.forEach(dto -> {
            String key = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouse(
                    key, dto, itemWareHouseDTOByMap, processItemWarehouseHistories, false
            );
            itemWareHouseDTOByMap.put(key, itemWarehouseDTO);

            String itemSiteKey = isCompany
                    ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                    : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
            double newAvailable = Optional.ofNullable(dto.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Xu ly InvTransaction de tinh gia trung binh
        invTransactionDTOGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = InvHeaderBusiness.buildOrUpdateItemSiteBase(
                    context,
                    itemSiteKey,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastInvTransactionDTOByMap,
                    list,
                    processItemSiteHistories
            );
            processItemSites.add(itemSiteDTO);
        });

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWarehouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWarehouses), connection, context);
            CommonUtils.saveBatch(ItemWarehouseHistoryDTO.class.getSimpleName(), processItemWarehouseHistories.size(), c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, processItemWarehouseHistories), connection, context);
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);
            CommonUtils.saveBatch(ItemSiteHistoryDTO.class.getSimpleName(), processItemSiteHistories.size(), c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, processItemSiteHistories), connection, context);
            CommonUtils.saveBatch(LotMasterDTO.class.getSimpleName(), processLotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, processLotMasters), connection, context);
            CommonUtils.saveBatch(LotHistoryDTO.class.getSimpleName(), processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);
            CommonUtils.saveBatch(InvTransactionDTO.class.getSimpleName(), invTransactions.size(), c -> invTransactionCustomRepo.processUpdateByLot(c, context, invTransactions), connection, context);

            invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GoodsReceiveCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

    @Override
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        return Map.of();
    }

}
