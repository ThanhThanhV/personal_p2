package com.xdp.inv.strategy.gi;

import com.xdp.inv.dto.*;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.exceptions.BusinessException;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;

/**
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua So luong LotMaster theo Pricing method (AVG, FIFO, LIFO , FEFO)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GoodsIssuesCalculationStrategy
        extends AbstractCalculationStrategy
        implements CalculationStrategy<InvHeader> {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeader invHeader, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(
                invHeader, prevStatus, getType(), isThrow
        );

        List<ItemWarehouseDTO> processItemWareHouses = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<InvTransactionDTO>> invTransactionDTOSiteGroupByMap = new HashMap<>();
        Map<String, List<InvTransactionDTO>> invTransactionDTOWareshouseGroupByMap = new HashMap<>();
        Map<String, InvTransactionDTO> lastInvTransactionDTOByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();

        for (InvTransactionDTO tranDTO : invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), invHeader.getId())) {
            Optional.ofNullable(tranDTO.getFromSite()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getFromWarehouse()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);

            String itemSiteKey = StringUtils.buildMultiKey(tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getFromSite());
            String itemWarehouseKey = StringUtils.buildMultiKey(tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getFromSite(), tranDTO.getFromWarehouse());

            // Gom group theo key
            invTransactionDTOSiteGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Gom group theo key
            invTransactionDTOWareshouseGroupByMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemWarehouseKey, tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastInvTransactionDTOByMap.merge(itemSiteKey, tranDTO, (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);
        }

        // Lay thong tin LotMasterDTO
        List<LotMasterDTO> lotMasterDTOs = getLotMasterDTOs(context, Set.of(-1L), itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasterDTOs)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = getItemSiteDTOByMap(context, siteIds, itemIds);

        // Map thong tin LotMasterDTO theo key: unit + itemId + siteId + warehouseId
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = new HashMap<>();

        // Xu ly du lieu Tu LotMaster
        lotMasterDTOs.forEach(dto -> {
            String key = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            // Gom group theo key
            lotMasterDTOGroupByMap
                    .computeIfAbsent(key, k -> new ArrayList<>())
                    .add(dto);
        });

        // Xu ly InvTransaction de tinh gia trung binh
        invTransactionDTOSiteGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = InvHeaderBusiness.buildOrUpdateItemSiteBase(
                    context,
                    itemSiteKey,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    lastInvTransactionDTOByMap,
                    list,
                    processItemSiteHistories,
                    false, // decrease
                    InvTransactionDTO::getQuantity,
                    InvTransactionDTO::getUnitCost
            );
            processItemSites.add(itemSiteDTO);
        });

        // Xu ly tru so luong tren cac Lot theo phuong phap...
        invTransactionDTOWareshouseGroupByMap.forEach((itemWarehouseKey, listDTO) -> {
            ItemWarehouseDTO itemWarehouseDTO = itemWareHouseDTOByMap.get(itemWarehouseKey);
            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.item_warehouse_validate_not_found, isThrow);
                return;
            }

            processItemWarehouseHistories.add(InvHeaderBusiness.buildItemWarehouseHistory(itemWarehouseDTO));

            List<LotMasterDTO> listLotMasterDTO = lotMasterDTOGroupByMap.getOrDefault(itemWarehouseKey, new ArrayList<>());
            if (ObjectUtils.isEmpty(listLotMasterDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
                return;
            }

            InvHeaderBusiness.sortLotMasters(listLotMasterDTO, pricingMethodByMap.get(itemWarehouseKey));

            double totalQty = 0D;
            for (InvTransactionDTO dto : listDTO) {
                totalQty += Optional.ofNullable(dto.getQuantity()).orElse(0D);
                InvHeaderBusiness.processTransactionDTO(dto, listLotMasterDTO, invHeader, itemWarehouseKey, processLotHistories);
            }

            itemWarehouseDTO.setAllocated(itemWarehouseDTO.getAvailable() - totalQty);
            processItemWareHouses.add(itemWarehouseDTO);
        });

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWareHouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWareHouses), connection, context);
            CommonUtils.saveBatch(ItemWarehouseHistoryDTO.class.getSimpleName(), processItemWarehouseHistories.size(), c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, processItemWarehouseHistories), connection, context);
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);
            CommonUtils.saveBatch(ItemSiteHistoryDTO.class.getSimpleName(), processItemSiteHistories.size(), c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, processItemSiteHistories), connection, context);
            CommonUtils.saveBatch(LotMaster.class.getSimpleName(), lotMasterDTOs.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, lotMasterDTOs), connection, context);
            CommonUtils.saveBatch(LotHistory.class.getSimpleName(), processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GoodsIssuesCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

}
