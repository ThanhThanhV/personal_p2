package com.xdp.inv.strategy.adjust;

import com.xdp.inv.dto.*;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderRecord;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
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
public class LotAdjustCalculationStrategy extends AbstractCalculationStrategy implements CalculationStrategy<InvHeaderRecord> {

    final LotMasterRepo lotMasterRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;

    protected LotAdjustCalculationStrategy(
            DataSource dataSource,
            InvTransactionRepo invTransactionRepo,
            ItemSiteRepo itemSiteRepo,
            ItemSiteCustomRepo itemSiteCustomRepo,
            ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo,
            ItemWarehouseRepo itemWarehouseRepo,
            ItemWarehouseCustomRepo itemWarehouseCustomRepo,
            ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo,
            LotTransactionRepo lotTransactionRepo,
            LotTransactionCustomRepo lotTransactionCustomRepo,
            LotMasterRepo lotMasterRepo,
            LotMasterCustomRepo lotMasterCustomRepo,
            LotHistoryCustomRepo lotHistoryCustomRepo
    ) {
        super(
                dataSource,
                invTransactionRepo,
                itemSiteRepo,
                itemSiteCustomRepo,
                itemSiteHistoryCustomRepo,
                itemWarehouseRepo,
                itemWarehouseCustomRepo,
                itemWarehouseHistoryCustomRepo,
                lotTransactionRepo,
                lotTransactionCustomRepo
        );
        this.lotMasterRepo = lotMasterRepo;
        this.lotMasterCustomRepo = lotMasterCustomRepo;
        this.lotHistoryCustomRepo = lotHistoryCustomRepo;
    }

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.ADJ.name();
    }

    @Override
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderRecord request, boolean isThrow) {
        InvHeader invHeader = request.invHeader();
        Map<String, Object> result = InvHeaderValidator.validate(invHeader, prevStatus, ApplicationConstants.TransactionType.ADJ.name(), isThrow);

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        Map<String, List<LotTransactionDTO>> lotTransactionDTOGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<String> units = new HashSet<>();

        // Lay command tu transCode
        String command = ApplicationConstants.AdjustmentType.fromCode(invHeader.getTransCode())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions =
                lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeader.getId());

        for (LotTransactionDTO dto : lotTransactions) {
            // Group by unit + itemId + siteId
            String groupKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
            lotTransactionDTOGroupByMap
                    .computeIfAbsent(groupKey, k -> new ArrayList<>())
                    .add(dto);

            // Map theo lotId + itemId + siteId + warehouseId
            String mapKey = StringUtils.buildMultiKey(
                    dto.getLotId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId()
            );
            lotTransactionMap.put(mapKey, dto);

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionByMap.merge(groupKey, dto, (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);

            Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(dto.getUnit()).ifPresent(units::add);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds, units);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = getItemSiteDTOByMap(context, siteIds, itemIds, units);

        // Lay danh sach LotMaster can dieu chinh
        List<LotMaster> lotMasters =
                lotMasterRepo.findDataForAdjustLot(
                        context.getCompanyId(), lotIds, itemIds,
                        siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
                );

        if (ObjectUtils.isEmpty(lotMasters)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        List<LotMaster> processLotMasters = new ArrayList<>();
        List<LotHistory> processLotHistories = new ArrayList<>();
        List<ItemWarehouseDTO> processItemWareHouses = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();

        // Xu ly tung Lot
        lotMasters.forEach(itemLot -> {
            String key = StringUtils.buildMultiKey(
                    itemLot.getId(), itemLot.getItemId(), itemLot.getSiteId(), itemLot.getWarehouseId()
            );
            LotTransactionDTO lotTransactionDTO = lotTransactionMap.get(key);
            if (ObjectUtils.isEmpty(lotTransactionDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
                return;
            }

            // Tao ra du lieu cu
            LotMaster oldEntity = MapperUtils.copy(itemLot, new LotMaster());

            // Dieu chinh So luong & Don gia
            double adjustQty = Optional.ofNullable(lotTransactionDTO.getQuantity()).orElse(0D);
            double quantity = itemLot.getQuantity() + adjustQty;

            itemLot.setAvailable(quantity);
            itemLot.setTotalAmount(BigDecimal.valueOf(itemLot.getAvailable() * itemLot.getUnitCost()));
            processLotMasters.add(itemLot);

            // Tao ra du lieu lich su cu va moi
            LotHistory newHistory = InvHeaderBusiness.buildLotHistory(itemLot, invHeader, command);
            newHistory.setQuantity(quantity);
            newHistory.setTotalAmount(BigDecimal.valueOf(newHistory.getQuantity() * newHistory.getUnitCost()));

            LotHistory oldHistory = InvHeaderBusiness.buildLotHistory(oldEntity, invHeader, command);
            processLotHistories.add(newHistory);
            processLotHistories.add(oldHistory);

            // Xu ly ItemWareHouse
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouse(key, itemLot, itemWareHouseDTOByMap, processItemWarehouseHistories);
            processItemWareHouses.add(itemWarehouseDTO);

            // Update totalAvailableByMap
            String itemSiteKey = StringUtils.buildMultiKey(itemLot.getUnit(), itemLot.getItemId(), itemLot.getSiteId());
            double newAvailable = Optional.ofNullable(itemWarehouseDTO.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Xu ly ItemTransaction de tinh gia trung binh
        List<ItemSiteDTO> processItemSites = lotTransactionDTOGroupByMap
                .entrySet()
                .stream()
                .map(entry -> InvHeaderBusiness.buildOrUpdateItemSiteV3(
                        context,
                        entry.getKey(),
                        itemSiteDTOByMap,
                        totalAvailableByMap,
                        lastLotTransactionByMap,
                        entry.getValue()
                ))
                .toList();

        isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(LotMaster.class.getSimpleName(), processLotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, processLotMasters), connection, context);
            CommonUtils.saveBatch(LotHistory.class.getSimpleName(), processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);
            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWareHouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWareHouses), connection, context);
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", LotAdjustCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

}
