package com.xdp.inv.strategy.gi;

import com.xdp.inv.dto.*;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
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

    final LotMasterRepo lotMasterRepo;

    public GoodsIssuesCalculationStrategy(LotMasterRepo lotMasterRepo) {
        this.lotMasterRepo = lotMasterRepo;
    }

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
        List<LotHistory> processLotHistories = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<String> units = new HashSet<>();

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<InvTransactionDTO>> invTransactionDTOGroupByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();

        for (InvTransactionDTO tranDTO : invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), invHeader.getId())) {
            Optional.ofNullable(tranDTO.getFromSite()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getFromWarehouse()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(tranDTO.getUnit()).ifPresent(units::add);

            String itemWarehouseKey = StringUtils.buildMultiKey(tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getFromSite(), tranDTO.getFromWarehouse());

            // Gom group theo key
            invTransactionDTOGroupByMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemWarehouseKey, tranDTO.getPricingMethod());
        }

        List<LotMaster> lotMasters = lotMasterRepo.findDataForAdjustLot(
                context.getCompanyId(), Set.of(-1L), itemIds, siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
        );

        if (ObjectUtils.isEmpty(lotMasters)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds, units);

        // Map thong tin LotMaster theo key: unit + itemId + siteId + warehouseId
        Map<String, List<LotMaster>> lotMasterGroupByMap = new HashMap<>();

        // Xu ly du lieu Tu LotMaster
        lotMasters.forEach(lotMaster -> {
            String key = StringUtils.buildMultiKey(lotMaster.getUnit(), lotMaster.getItemId(), lotMaster.getSiteId(), lotMaster.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouseDiff(key, lotMaster, itemWareHouseDTOByMap, processItemWarehouseHistories);
            processItemWareHouses.add(itemWarehouseDTO);

            // Gom group theo key
            lotMasterGroupByMap
                    .computeIfAbsent(key, k -> new ArrayList<>())
                    .add(lotMaster);
        });

        // Xu ly tru so luong tren cac Lot theo phuong phap...
        invTransactionDTOGroupByMap.forEach((itemWarehouseKey, listDTO) -> {
            // Danh sach lot cho item-warehouse
            List<LotMaster> listLotMaster = lotMasterGroupByMap.getOrDefault(itemWarehouseKey, new ArrayList<>());
            if (ObjectUtils.isEmpty(lotMasters)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
            }

            // Phuong phap tinh gia
            String pricingMethod = pricingMethodByMap.get(itemWarehouseKey);

            // Sap xep Lot theo phuong phap tinh gia
            if ("FIFO".equalsIgnoreCase(pricingMethod)) {
                listLotMaster.sort(Comparator.comparing(LotMaster::getCreateDate));
            } else if ("LIFO".equalsIgnoreCase(pricingMethod)) {
                listLotMaster.sort(Comparator.comparing(LotMaster::getCreateDate).reversed());
            }
            // Voi AVG chi lay gia trung binh nen khong can sap xep

            // Xu ly tung transaction DTO
            for (InvTransactionDTO dto : listDTO) {
                double remainQty = Optional.ofNullable(dto.getQuantity()).orElse(0D);

                for (LotMaster lot : lotMasters) {
                    if (remainQty <= 0) break;

                    double available = Optional.ofNullable(lot.getAvailable()).orElse(0D);
                    if (available <= 0) continue;

                    double deduct = Math.min(available, remainQty);

                    // Tru so luong tren Lot
                    lot.setAvailable(available - deduct);

                    remainQty -= deduct;

                    // Them du lieu vao lich su Lot
                    processLotHistories.add(InvHeaderBusiness.buildLotHistory(lot, invHeader, ApplicationConstants.Command.DECREASE.name()));
                }

                if (remainQty > 0) {
                    throw new BusinessException("1997", "Không đủ tồn kho cho itemWarehouseKey: " + itemWarehouseKey);
                }
            }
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
            CommonUtils.saveBatch(LotMaster.class.getSimpleName(), lotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, lotMasters), connection, context);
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
