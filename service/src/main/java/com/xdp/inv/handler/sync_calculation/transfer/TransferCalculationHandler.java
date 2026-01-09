package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CommonUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.transaction.Transactional;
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

/**
 * Transaction - Transfer - Inventory: Dieu chuyen Giao dich cung nha may khac kho
 * Type: INV-TRN
 * Khi phe duyet ---> Tinh toan lai So luong So tien vao LotMaster va LotHistory
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransferCalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.TRN.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        Map<String, Object> result = CalculationValidator.validate(
                invHeaderDTO, prevStatus, ApplicationConstants.TransactionType.TRN.name(), checkApprovedStatuses, isThrow
        );

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        boolean isCompany = scmProperties.getCalculate().isCompany(context.getCompanyId());

        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        //
        Map<String, List<LotTransactionDTO>> lotTransactionDTOGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        // Map<String, LotTransactionDTO> lastLotTransactionByMap = new HashMap<>();
        Map<String, Double> totalSourceAvailableByMap = new HashMap<>();
        Map<String, Double> totalTargetAvailableByMap = new HashMap<>();
        // Map<String, String> pricingMethodByMap = new HashMap<>();
        //
        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();

        // Helper Xu ly Source va Target
        BiConsumer<LotTransactionDTO, Boolean> processTransaction = (dto, isTarget) -> {
            String groupKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
            lotTransactionDTOGroupByMap.computeIfAbsent(groupKey, k -> new ArrayList<>()).add(dto);

            String lotTransactionKey = CalculationBusiness.buildKeyLotTransaction(dto);
            lotTransactionMap.put(lotTransactionKey, dto);

            // Lay giao dich moi nhat
            /*lastLotTransactionByMap.merge(groupKey, dto, (oldVal, newVal) ->
                    newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);*/

            // Phuong thuc tinh gia
            // pricingMethodByMap.put(groupKey, dto.getPricingMethod());

            if (!isTarget) {
                Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
                Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
                Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
            }
        };

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionCustomRepo.getListBy(
                context, invHeaderDTO.getId(), ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L)
        );

        if (ObjectUtils.isEmpty(lotTransactions)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
        }

        lotTransactions.forEach(sourceDTO -> {
            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(sourceDTO.getUnitBase(), sourceDTO.getUnit())) {
                // Gan cho TransactionDTO
                Double baseQuantity = itemExchangeService.convertQuantity(context, sourceDTO.getItemId(), sourceDTO.getUnit(), sourceDTO.getUnitBase(), sourceDTO.getQuantity());
                sourceDTO.setUnit(sourceDTO.getUnitBase());
                sourceDTO.setQuantity(baseQuantity);
            }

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
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);

        // Lay du lieu va Map LotMaster
        Map<String, LotMasterDTO> lotMasterDTOByMap = getLotMasterDTOByMap(context, lotIds, itemIds, siteIds, warehouseIds);

        if (lotMasterDTOByMap.isEmpty()) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
        }

        // Kiem tra Transaction map co bi thieu Key nao khong
        boolean hasMissingTransaction = lotMasterDTOByMap.keySet().stream()
                .anyMatch(key -> !lotTransactionMap.containsKey(key));

        if (hasMissingTransaction) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
        }

        // Xu ly dieu chinh LotMaster & LotHistory
        lotTransactions.forEach(dto -> {
            LotTransactionTransferDTO transferDTO = dto.getLotTransactionTransferDTO();
            String targetKey = CalculationBusiness.buildKeyLotTransaction(dto, transferDTO);

            String sourceKey = CalculationBusiness.buildKeyLotTransaction(dto);
            LotMasterDTO sourceDTO = lotMasterDTOByMap.get(sourceKey);
            if (ObjectUtils.isEmpty(sourceDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot_source, isThrow);
                return;
            }
            if (sourceDTO.getAvailable() <= 0D) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability, isThrow);
                return;
            }

            // Source: Giam ve 0, Luu ban cu + Lich su
            LotMasterDTO oldSourceDTO = MapperUtils.copy(sourceDTO, new LotMasterDTO());
            // Dieu chinh Lot nguon
            adjustLotToZero(sourceDTO);
            processLotMasters.add(sourceDTO);
            processLotHistories.add(LotHistoryDTO.buildHistory(
                    sourceDTO, oldSourceDTO, invHeaderDTO, dto,
                    ApplicationConstants.Command.DECREASE.name())
            );

            // Target: Cong so luong, luu ban cu + Lich su
            LotMasterDTO targetDTO = lotMasterDTOByMap.get(targetKey);
            LotMasterDTO oldTargetDTO = null;
            if (ObjectUtils.isEmpty(targetDTO)) {
                // Tao lo dich
                targetDTO = MapperUtils.copy(sourceDTO, new LotMasterDTO());
                String code = generateCode(context, Map.of("ITEM", targetDTO.getItemCode()));
                targetDTO.setCode(code);
                targetDTO.setTransCode(invHeaderDTO.getTransCode());
                targetDTO.setId(snowflakeId.nextId());
                targetDTO.setSiteId(transferDTO.getSiteId());
                targetDTO.setWarehouseId(transferDTO.getWarehouseId());
                targetDTO.setLocationId(transferDTO.getLocationId());
                targetDTO.setStatus(ApplicationConstants.STATE_ACTIVE);
                targetDTO.setNew(true);
            } else {
                // Tao ra Lich su cho du lieu cu
                oldTargetDTO = MapperUtils.copy(targetDTO, new LotMasterDTO());
            }

            // Dieu chinh Lot dich
            mergeLot(targetDTO, oldSourceDTO);
            processLotMasters.add(targetDTO);
            processLotHistories.add(LotHistoryDTO.buildHistory(
                    targetDTO, oldTargetDTO, invHeaderDTO, dto, oldSourceDTO.getId(),
                    ApplicationConstants.Command.INCREASE.name())
            );

            // Xu ly Item Site & Item Site History
            String sourceItemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto, false);
            String targetItemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto, true);

            // Xu ly ItemWarehouse & ItemWarehouseHistory
            String sourceItemWarehouseKey = StringUtils.buildMultiKey(dto.getUnitBase(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            String targetItemWarehouseKey = StringUtils.buildMultiKey(dto.getUnitBase(), dto.getItemId(), transferDTO.getSiteId(), transferDTO.getWarehouseId());

            Object[][] itemWarehouseEntries = {
                    {sourceItemWarehouseKey, oldSourceDTO},
                    {targetItemWarehouseKey, targetDTO}
            };

            for (Object[] entry : itemWarehouseEntries) {
                String key = (String) entry[0];
                LotMasterDTO lotMasterDTO = (LotMasterDTO) entry[1];

                // Nguon se giam
                boolean source = key.equals(sourceItemWarehouseKey);

                // Xu ly ItemWarehouse
                ItemWarehouseDTO itemWarehouseDTO = CalculationBusiness.processItemWarehouse(
                        key, invHeaderDTO, lotMasterDTO, dto, null,
                        itemWareHouseDTOByMap, processItemWarehouseHistories, !source
                );
                itemWareHouseDTOByMap.put(key, itemWarehouseDTO);

                // Update totalAvailableByMap
                double available = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D);
                totalSourceAvailableByMap.put(sourceItemSiteKey, available);
                totalTargetAvailableByMap.put(targetItemSiteKey, available);
            }

            // Cap nhap Item Site va Item Site History
            CalculationBusiness.processItemSiteForTransfer(
                    context,
                    sourceItemSiteKey,
                    targetItemSiteKey,
                    invHeaderDTO,
                    totalSourceAvailableByMap,
                    totalTargetAvailableByMap,
                    itemSiteDTOByMap,
                    processItemSiteHistories
            );
        });

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Du lieu ItemSite can xu ly
        List<ItemSiteDTO> processItemSites = new ArrayList<>(itemSiteDTOByMap.values());

        isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(LotMasterDTO.class.getSimpleName(), processLotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, processLotMasters), connection, context);
            CommonUtils.saveBatch(LotHistoryDTO.class.getSimpleName(), processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);
            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWarehouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWarehouses), connection, context);
            CommonUtils.saveBatch(ItemWarehouseHistoryDTO.class.getSimpleName(), processItemWarehouseHistories.size(), c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, processItemWarehouseHistories), connection, context);
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);
            CommonUtils.saveBatch(ItemSiteHistoryDTO.class.getSimpleName(), processItemSiteHistories.size(), c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, processItemSiteHistories), connection, context);

            invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);

            connection.commit();
        } catch (Exception e) {
            log.error("---> LotTransferCalculationStrategy.calculate() ---> Catch: {}", e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        return null;
    }

    @Override
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        return Map.of();
    }

    private void adjustLotToZero(LotMasterDTO lot) {
        lot.setAvailable(0D);
        lot.setQuantity(0D);
        lot.setTotalAmount(BigDecimal.ZERO);
    }

    private void mergeLot(LotMasterDTO target, LotMasterDTO source) {
        if (ObjectUtils.isEmpty(source)) {
            return;
        }

        target.setAvailable(target.getAvailable() + source.getAvailable());
        if (target.isNew()) {
            target.setQuantity(target.getQuantity() + source.getQuantity());
        }

        double unitCost = ObjectUtils.isEmpty(target.getUnitCost()) || Objects.equals(target.getUnitCost(), 0D)
                ? source.getUnitCost()
                : target.getUnitCost();

        target.setUnitCost(unitCost);
        target.setTotalAmount(BigDecimal.valueOf(target.getUnitCost() * target.getAvailable()));
    }

}
