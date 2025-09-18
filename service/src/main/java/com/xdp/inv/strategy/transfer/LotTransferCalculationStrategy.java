package com.xdp.inv.strategy.transfer;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.LotTransactionTransferDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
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
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/**
 * Transaction - Transfer - Inventory: Dieu chuyen Giao dich cung nha may khac kho
 * Type: INV-TRN
 * Khi phe duyet ---> Tinh toan lai So luong So tien vao LotMaster va LotHistory
 */
@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotTransferCalculationStrategy implements CalculationStrategy<InvHeader> {

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    final LotTransactionCustomRepo lotTransactionCustomRepo;
    final ItemSiteRepo itemSiteRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final LotMasterRepo lotMasterRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;

    final CodeGeneratorService codeGeneratorService;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.INV.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, InvHeader invHeader, boolean isThrow) {
        Map<String, Object> result = InvHeaderValidator.validate(invHeader, ApplicationConstants.TransactionType.INV.name(), isThrow);

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<String> units = new HashSet<>();
        Map<String, List<LotTransactionDTO>> lotTransactionDTOGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionByMap = new HashMap<>();

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionCustomRepo.getListBy(
                context, invHeader.getId(), ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L)
        );

        // Helper Xu ly Source va Target
        BiConsumer<LotTransactionDTO, Boolean> processTransaction = (dto, isTarget) -> {
            String groupKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
            lotTransactionDTOGroupByMap
                    .computeIfAbsent(groupKey, k -> new ArrayList<>())
                    .add(dto);

            String mapKey = StringUtils.buildMultiKey(dto.getLotId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            lotTransactionMap.put(mapKey, dto);

            lastLotTransactionByMap.merge(groupKey, dto, (oldVal, newVal) ->
                    newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);

            if (!isTarget) {
                Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
                Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
                Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
                Optional.ofNullable(dto.getUnit()).ifPresent(units::add);
            }
        };

        lotTransactions.forEach(sourceDTO -> {
            LotTransactionTransferDTO transferDTO = sourceDTO.getLotTransactionTransferDTO();

            if (ObjectUtils.isEmpty(transferDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
                return;
            } else {
                Optional.ofNullable(transferDTO.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(transferDTO.getWarehouseId()).ifPresent(warehouseIds::add);

                LotTransactionDTO targetDTO = MapperUtils.copy(sourceDTO, new LotTransactionDTO());
                targetDTO.setId(transferDTO.getId());
                targetDTO.setSiteId(transferDTO.getSiteId());
                targetDTO.setWarehouseId(transferDTO.getWarehouseId());
                targetDTO.setQuantity(-transferDTO.getQuantity());
                targetDTO.setUnitCost(transferDTO.getUnitCost());
                targetDTO.setRefType(transferDTO.getRefType());

                processTransaction.accept(targetDTO, true);
            }

            // Xu ly sourceDTO
            processTransaction.accept(sourceDTO, false);
        });

        isError = result.get("status").equals("error");
        if (isError) {
            return result;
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

        // Lay du lieu va Map LotMaster
        Map<String, LotMaster> lotMasterByMap = lotMasterRepo.findDataForAdjustLot(
                        context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
                ).stream()
                .collect(Collectors.toMap(
                        lm -> StringUtils.buildMultiKey(lm.getId(), lm.getItemId(), lm.getSiteId(), lm.getWarehouseId()),
                        lm -> lm
                ));

        if (lotMasterByMap.isEmpty()) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
        }

        // Kiem tra Transaction map co bi thieu Key nao khong
        boolean hasMissingTransaction = lotMasterByMap.keySet().stream()
                .anyMatch(key -> !lotTransactionMap.containsKey(key));

        if (hasMissingTransaction) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        List<LotMaster> processLotMasters = new ArrayList<>();
        List<LotHistory> processLotHistories = new ArrayList<>();
        List<ItemWareHouse> processItemWareHouses = new ArrayList<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();

        // Xu ly dieu chinh LotMaster & LotHistory
        lotTransactions.forEach(dto -> {
            String sourceKey = StringUtils.buildMultiKey(dto.getLotId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            LotTransactionTransferDTO transferDTO = dto.getLotTransactionTransferDTO();

            String targetKey = StringUtils.buildMultiKey(dto.getLotId(), dto.getItemId(), transferDTO.getSiteId(), transferDTO.getWarehouseId());

            LotMaster source = lotMasterByMap.get(sourceKey);
            if (ObjectUtils.isEmpty(source)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot_source, isThrow);
                return;
            }
            if (source.getAvailable() <= 0D) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability, isThrow);
                return;
            }

            // Source: Giam về 0, Luu ban cu + Lich su
            LotMaster oldSource = MapperUtils.copy(source, new LotMaster());
            adjustLotToZero(source);
            processLotMasters.add(source);
            processLotHistories.addAll(List.of(
                    InvHeaderBusiness.buildLotHistory(oldSource, invHeader, ApplicationConstants.Command.DECREASE.name()),
                    InvHeaderBusiness.buildLotHistory(source, invHeader, ApplicationConstants.Command.DECREASE.name())
            ));

            // Target: Cong so luong, luu ban cu + Lich su
            LotMaster target = lotMasterByMap.get(targetKey);
            if (ObjectUtils.isEmpty(target)) {
                // Tao lo dich
                target = MapperUtils.copy(source, new LotMaster());
                String code = generateCode(context, Map.of("ITEM", target.getItemCode()));
                target.setCode(code);
                target.setTransCode(invHeader.getTransCode());
                target.setId(snowflakeId.nextId());
                target.setWarehouseId(transferDTO.getWarehouseId());
                target.setStatus(ApplicationConstants.STATE_ACTIVE);
            }

            LotMaster oldTarget = MapperUtils.copy(target, new LotMaster());
            mergeLot(target, oldSource);
            processLotMasters.add(target);
            processLotHistories.addAll(List.of(
                    InvHeaderBusiness.buildLotHistory(oldTarget, invHeader, ApplicationConstants.Command.INCREASE.name()),
                    InvHeaderBusiness.buildLotHistory(target, invHeader, ApplicationConstants.Command.INCREASE.name())
            ));

            Object[][] entries = {
                    {sourceKey, source},
                    {targetKey, target}
            };

            for (Object[] entry : entries) {
                String key = (String) entry[0];
                LotMaster lot = (LotMaster) entry[1];

                // Xu ly ItemWareHouse
                ItemWareHouse itemWareHouse = key.equals(sourceKey)
                        ? InvHeaderBusiness.buildOrUpdateItemWarehouseDiff(key, itemWareHouseByMap, lot)
                        : InvHeaderBusiness.buildOrUpdateItemWarehouse(key, itemWareHouseByMap, lot);
                processItemWareHouses.add(itemWareHouse);

                // Update totalAvailableByMap
                String itemSiteKey = StringUtils.buildMultiKey(lot.getUnit(), lot.getItemId(), lot.getSiteId());
                double available = Optional.ofNullable(lot.getAvailable()).orElse(0D);
                totalAvailableByMap.merge(itemSiteKey, available, Double::sum);
            }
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
            log.error("---> LotTransferCalculationStrategy.calculate() ---> Catch: {}", e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        }

        return result;
    }

    private void adjustLotToZero(LotMaster lot) {
        lot.setAvailable(0D);
        lot.setQuantity(0D);
        lot.setTotalAmount(BigDecimal.ZERO);
    }

    private void mergeLot(LotMaster target, LotMaster from) {
        target.setAvailable(target.getAvailable() + from.getAvailable());
        target.setQuantity(target.getQuantity() + from.getQuantity());
        target.setTotalAmount(BigDecimal.valueOf(target.getUnitCost() * target.getQuantity()));
    }

    private String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return codeGeneratorService.generateCode(context, "Lot", null, request);
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

}
