package com.xdp.inv.strategy.gi;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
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
        implements CalculationStrategy<InvHeaderDTO> {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(
                invHeaderDTO, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Lay danh sach va Map Item tu LotTransaction
        Map<String, List<LotTransactionDTO>> lotTransactionDTOSiteGroupByMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionDTOWareshouseGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionDTOByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<Long, String> pricingMethodItemByMap = new HashMap<>();

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeaderDTO.getId())
                .toList();

        if (lotTransactions.isEmpty()) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
        }

        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                // Gan cho TransactionDTO
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            }

            String itemSiteKey = StringUtils.buildMultiKey(tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getSiteId());
            String itemWarehouseKey = StringUtils.buildMultiKey(tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getSiteId(), tranDTO.getWarehouseId());

            // Gom group theo key
            lotTransactionDTOSiteGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Gom group theo key
            lotTransactionDTOWareshouseGroupByMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());
            pricingMethodItemByMap.put(tranDTO.getItemId(), tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionDTOByMap.put(itemSiteKey, tranDTO);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = getItemSiteDTOByMap(context, siteIds, itemIds);

        // Map thong tin LotMasterDTO theo key: unit + itemId + siteId + warehouseId
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = getLotMasterDTOGroupByMap(context, Set.of(-1L), itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasterDTOGroupByMap)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        // Xu ly InvTransaction de tinh gia trung binh
        lotTransactionDTOSiteGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = InvHeaderBusiness.buildOrUpdateItemSiteForGI(
                    context,
                    itemSiteKey,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastLotTransactionDTOByMap,
                    list,
                    processItemSiteHistories,
                    false, // decrease
                    LotTransactionDTO::getQuantity,
                    LotTransactionDTO::getUnitCost,
                    LotTransactionDTO::getStandardCost
            );
            processItemSites.add(itemSiteDTO);
        });

        // Xu ly tru so luong tren cac Lot theo phuong phap...
        Map<Long, LotMasterDTO> updateLotMasterDTOByMap = new HashMap<>();
        lotTransactionDTOWareshouseGroupByMap.forEach((itemWarehouseKey, listDTO) -> {
            ItemWarehouseDTO itemWarehouseDTO = itemWareHouseDTOByMap.get(itemWarehouseKey);
            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.item_warehouse_validate_not_found, isThrow);
                return;
            }

            // Tao ra lich su truoc khi thay doi
            processItemWarehouseHistories.add(InvHeaderBusiness.buildItemWarehouseHistory(itemWarehouseDTO, true));

            List<LotMasterDTO> listLotMasterDTO = lotMasterDTOGroupByMap.getOrDefault(itemWarehouseKey, new ArrayList<>());
            if (ObjectUtils.isEmpty(listLotMasterDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow);
                return;
            }

            double totalQty = 0D;
            for (LotTransactionDTO dto : listDTO) {
                totalQty += Optional.ofNullable(dto.getQuantity()).orElse(0D);
                InvHeaderBusiness.processTransactionDTO(
                        dto, listLotMasterDTO, invHeaderDTO, itemWarehouseKey,
                        processLotHistories, pricingMethodItemByMap, updateLotMasterDTOByMap
                );
            }

            itemWarehouseDTO.setAllocated(itemWarehouseDTO.getAllocated() - totalQty);
            itemWarehouseDTO.setOnHand(itemWarehouseDTO.getOnHand() - totalQty);
            itemWarehouseDTO.setAvailable(itemWarehouseDTO.getOnHand() - itemWarehouseDTO.getAllocated());

            // Tao ra lich su sau khi thay doi
            processItemWarehouseHistories.add(InvHeaderBusiness.buildItemWarehouseHistory(itemWarehouseDTO, false));

            // Gan lai du lieu duoc cap nhap
            itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
        });

        // Du lieu LotMaster can xu ly
        List<LotMasterDTO> processLotMasters = new ArrayList<>(updateLotMasterDTOByMap.values());

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        Connection connection = null;
        DataSource dataSource = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);
            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWarehouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWarehouses), connection, context);
            CommonUtils.saveBatch(ItemWarehouseHistoryDTO.class.getSimpleName(), processItemWarehouseHistories.size(), c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, processItemWarehouseHistories), connection, context);
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);
            CommonUtils.saveBatch(ItemSiteHistoryDTO.class.getSimpleName(), processItemSiteHistories.size(), c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, processItemSiteHistories), connection, context);
            CommonUtils.saveBatch(LotMasterDTO.class.getSimpleName(), processLotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, processLotMasters), connection, context);
            CommonUtils.saveBatch(LotHistoryDTO.class.getSimpleName(), processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);

            invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GoodsIssuesCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

    @Override
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        return null;
    }

    @Override
    @Transactional
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(
                invHeaderDTO, prevStatus, ApplicationConstants.TransactionType.TRN.name(), checkCancelStatuses, isThrow
        );

        // Lay danh sach va Map Item tu LotTransaction
        Map<String, Double> lotTransactionQtyByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Lay danh sach LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeaderDTO.getId())
                .toList();

        if (lotTransactions.isEmpty()) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
        }

        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            }

            String itemWarehouseKey = StringUtils.buildMultiKey(
                    tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getSiteId(), tranDTO.getWarehouseId()
            );

            double qty = Optional.ofNullable(tranDTO.getQuantity()).orElse(0D);
            lotTransactionQtyByMap.merge(itemWarehouseKey, qty, Double::sum);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Xu ly khoi phuc lai so lieu tren ItemWarehouse
        lotTransactionQtyByMap.forEach((itemWarehouseKey, recoverQty) -> {
            ItemWarehouseDTO itemWarehouseDTO = itemWareHouseDTOByMap.get(itemWarehouseKey);
            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.item_warehouse_validate_not_found, isThrow);
                return;
            }

            // Cap nhap lai ton kho
            itemWarehouseDTO.setAllocated(itemWarehouseDTO.getAllocated() - recoverQty);
            itemWarehouseDTO.setOnHand(itemWarehouseDTO.getOnHand() - recoverQty);
            itemWarehouseDTO.setAvailable(itemWarehouseDTO.getOnHand() - itemWarehouseDTO.getAllocated() + recoverQty);

            if (itemWarehouseDTO.getAllocated() < 0 || itemWarehouseDTO.getOnHand() < 0) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough, isThrow);
                return;
            }

            // Gan lai du lieu duoc cap nhap
            itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
        });

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(new HashSet<>(itemWareHouseDTOByMap.values()));

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        DataSource dataSource=getDataSource(context);
        Connection connection = null;
        try {
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWarehouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWarehouses), connection, context);

            // invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);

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
