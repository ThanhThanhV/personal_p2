package com.xdp.inv.strategy.adjust;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.repository.custom.LotHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Transaction - Adjust - Inventory: Dieu chinh Giao dich
 * Type: ADJ-IN (Tang) hoac ADJ-OUT (Giam)
 * Khi phe duyet ---> Tinh toan lai So luong So tien vao LotMaster va LotHistory
 */
@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAdjustCalculationStrategy implements CalculationStrategy<InvHeader> {

    final DataSource dataSource;

    final LotTransactionRepo lotTransactionRepo;
    final ItemSiteRepo itemSiteRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final LotMasterRepo lotMasterRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.ADJ.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, InvHeader invHeader, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(invHeader, ApplicationConstants.TransactionType.ADJ.name(), isThrow);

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
        Map<String, ItemWareHouse> itemWareHouseByMap = itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));

        // Lay danh sach va Map ItemSite
        Map<String, ItemSite> itemSiteByMap = itemSiteRepo
                .getItemSiteBy(context.getCompanyId(), siteIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));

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
        List<ItemWareHouse> processItemWareHouses = new ArrayList<>();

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
            ItemWareHouse itemWareHouse = InvHeaderBusiness.buildOrUpdateItemWarehouse(key, itemWareHouseByMap, itemLot);
            processItemWareHouses.add(itemWareHouse);

            // Update totalAvailableByMap
            String itemSiteKey = StringUtils.buildMultiKey(itemLot.getUnit(), itemLot.getItemId(), itemLot.getSiteId());
            double newAvailable = Optional.ofNullable(itemLot.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Xu ly ItemTransaction de tinh gia trung binh
        List<ItemSite> processItemSites = lotTransactionDTOGroupByMap
                .entrySet()
                .stream()
                .map(entry -> InvHeaderBusiness.buildOrUpdateItemSite(
                        context,
                        entry.getKey(),
                        itemSiteByMap,
                        totalAvailableByMap,
                        lastLotTransactionByMap,
                        entry.getValue(),
                        LotTransactionDTO::getQuantity,
                        r -> Optional.ofNullable(r.getUnitCost()).orElse(0D)
                ))
                .toList();

        isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        try (Connection connection = DataSourceUtils.getConnection(dataSource)) {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(LotMaster.class.getSimpleName(), processLotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, processLotMasters), connection, context);
            CommonUtils.saveBatch(LotHistory.class.getSimpleName(), processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);
            CommonUtils.saveBatch(ItemWareHouse.class.getSimpleName(), processItemWareHouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWareHouses), connection, context);
            CommonUtils.saveBatch(ItemSite.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", LotAdjustCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        }

        return result;
    }

}
