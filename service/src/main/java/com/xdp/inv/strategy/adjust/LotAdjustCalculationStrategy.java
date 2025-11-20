package com.xdp.inv.strategy.adjust;

import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.gi.GoodsIssuesCalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;

/**
 * Transaction - Adjust - Inventory: Dieu chinh Giao dich
 * Type: ADJ-IN (Tang) hoac ADJ-OUT (Giam)
 * Khi phe duyet ---> Tinh toan lai So luong So tien vao LotMaster va LotHistory
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAdjustCalculationStrategy
        extends AbstractCalculationStrategy
        implements CalculationStrategy<InvHeaderDTO> {


    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.ADJ.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(
                invHeaderDTO, prevStatus, ApplicationConstants.TransactionType.ADJ.name(), checkApprovedStatuses, isThrow
        );

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        boolean isCompany = scmProperties.getCalculate().isCompany(context.getCompanyId());

        Map<String, List<LotTransactionDTO>> lotTransactionDTOGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        // Lay command tu transCode
        String command = ApplicationConstants.AdjustmentType.fromCode(invHeaderDTO.getTransaction())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Dieu chinh Tang/Giam
        boolean increase = command.equals(ApplicationConstants.Command.INCREASE.name());

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeaderDTO.getId())
                .toList();

        if (lotTransactions.isEmpty()) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
        }

        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);

            // Neu la giam, ma trong he thong la so - thi ghi nhan lai so duong de tinh toan
            if (!increase) {
                tranDTO.setQuantity(Math.abs(tranDTO.getQuantity()));
            }

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                // Gan cho TransactionDTO
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            }

            // Group by unit + itemId + siteId
            String itemSiteKey = isCompany
                    ? StringUtils.buildMultiKey(tranDTO.getUnitBase(), tranDTO.getItemId(), 0)
                    : StringUtils.buildMultiKey(tranDTO.getUnitBase(), tranDTO.getItemId(), tranDTO.getSiteId());

            lotTransactionDTOGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionByMap.put(itemSiteKey, tranDTO);

            // Map theo lotId + itemId + siteId + warehouseId
            String mapKey = StringUtils.buildMultiKey(
                    tranDTO.getLotId(), tranDTO.getItemId(), tranDTO.getSiteId(), tranDTO.getWarehouseId()
            );
            lotTransactionMap.put(mapKey, tranDTO);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = isCompany
                ? getItemSiteDTOByMap(context, itemIds)
                : getItemSiteDTOByMap(context, siteIds, itemIds);

        // Lay danh sach LotMaster can dieu chinh
        List<LotMasterDTO> lotMasterDTOs = getLotMasterDTOs(context, lotIds, itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasterDTOs)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();

        // Xu ly tung Lot
        lotMasterDTOs.forEach(dto -> {
            String key = StringUtils.buildMultiKey(dto.getId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            LotTransactionDTO lotTransactionDTO = lotTransactionMap.get(key);
            if (ObjectUtils.isEmpty(lotTransactionDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
                return;
            }

            // Tao ra du lieu cu
            LotMasterDTO oldDTO = LotMasterDTO.copy(dto);

            // Dieu chinh So luong & Don gia
            double adjustQty = Optional.ofNullable(lotTransactionDTO.getQuantity())
                    .map(qty -> increase ? qty : -qty)
                    .orElse(0D);

            double available = dto.getAvailable() + adjustQty;

            if (available > 0 && ObjectUtils.isEmpty(dto.getStatus())) {
                dto.setStatus(ApplicationConstants.STATUS_ACTIVE);
            } else if (available < 0) {
                log.error("---> LotAdjustCalculationStrategy().calculate() ---> key: {}, available: {}", key, available);
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity, isThrow);
                return;
            }

            // dto.setQuantity(quantity);
            dto.setAvailable(available);
            dto.setTotalAmount(BigDecimal.valueOf(dto.getAvailable() * dto.getUnitCost()));
            dto.setInvHeaderId(invHeaderDTO.getId());
            processLotMasters.add(dto);

            // Tao ra du lieu lich su cu va moi (Co the la Tang/Giam)
            LotHistoryDTO newHistoryDTO = InvHeaderBusiness.buildLotHistory(dto, invHeaderDTO, command, increase);
            newHistoryDTO.setQuantity(available);
            newHistoryDTO.setTotalAmount(BigDecimal.valueOf(newHistoryDTO.getQuantity() * newHistoryDTO.getUnitCost()));
            processLotHistories.add(newHistoryDTO);

            // Tao ra Lich su cu se bi Giam
            LotHistoryDTO oldHistoryDTO = InvHeaderBusiness.buildLotHistory(oldDTO, invHeaderDTO, command, false);
            processLotHistories.add(oldHistoryDTO);

            // Xu ly ItemWarehouse
            String itemWarehouseKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouse(itemWarehouseKey, dto, itemWareHouseDTOByMap, processItemWarehouseHistories, false);
            itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);

            // Update totalAvailableByMap
            String itemSiteKey = isCompany
                    ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                    : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
            double newAvailable = Optional.ofNullable(dto.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Xu ly InvTransaction de tinh gia trung binh
        lotTransactionDTOGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = InvHeaderBusiness.buildOrUpdateItemSiteBase(
                    context,
                    itemSiteKey,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastLotTransactionByMap,
                    list,
                    processItemSiteHistories,
                    increase,
                    LotTransactionDTO::getQuantity,
                    LotTransactionDTO::getUnitCost,
                    LotTransactionDTO::getStandardCost
            );
            processItemSites.add(itemSiteDTO);
        });

        isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        Connection connection = null;;
        DataSource dataSource=null;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            dataSource=tenantManager.getCurrentDataSource();
            connection= DataSourceUtils.getConnection(dataSource);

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
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        return Map.of();
    }

}
