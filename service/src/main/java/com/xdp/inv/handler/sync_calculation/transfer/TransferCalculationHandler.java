package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.GenCodeType;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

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
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionCustomRepo.getListBy(
                context, Set.of(header.getId()), ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L)
        );

        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .lotTransactions(lotTransactions)
                .build();

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, false, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        super.saveBatchAll(context, header, result, false);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        return Map.of();
    }

    @Override
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        return Map.of();
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSync,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();

        if (ObjectUtils.isEmpty(lotTransactions)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
            result.setValidate(validate);
            return;
        }

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        //
        Map<String, List<LotTransactionDTO>> lotTransactionDTOGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Map<String, Double> totalSourceAvailableByMap = new HashMap<>();
        Map<String, Double> totalTargetAvailableByMap = new HashMap<>();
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

            if (!isTarget) {
                Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
                Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
                Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
            }
        };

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
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
                return;
            } else {
                Optional.ofNullable(transferDTO.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(transferDTO.getWarehouseId()).ifPresent(warehouseIds::add);

                LotTransactionDTO targetDTO = MapperUtils.copy(sourceDTO, new LotTransactionDTO());
                targetDTO.setId(transferDTO.getId());
                targetDTO.setSiteId(transferDTO.getSiteId());
                targetDTO.setWarehouseId(transferDTO.getWarehouseId());
                targetDTO.setLocationId(transferDTO.getLocationId());
                targetDTO.setQuantity(-transferDTO.getQuantity());
                targetDTO.setUnitCost(transferDTO.getUnitCost());
                targetDTO.setRefType(transferDTO.getRefType());

                processTransaction.accept(targetDTO, true);
            }

            // Xu ly sourceDTO
            processTransaction.accept(sourceDTO, false);
        });

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);

        // Lay du lieu va Map LotMaster
        Map<String, LotMasterDTO> lotMasterDTOByMap = lotService.getLotMasterDTOByMap(context, lotIds, itemIds, siteIds, warehouseIds);

        if (lotMasterDTOByMap.isEmpty()) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
            result.setValidate(validate);
            return;
        }

        // Kiem tra Transaction map co bi thieu Key nao khong
        boolean hasMissingTransaction = lotMasterDTOByMap.keySet().stream()
                .anyMatch(key -> !lotTransactionMap.containsKey(key));

        if (hasMissingTransaction) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot, isThrow);
            result.setValidate(validate);
            return;
        }

        // Xu ly dieu chinh LotMaster & LotHistory
        lotTransactions.forEach(dto -> {
            LotTransactionTransferDTO transferDTO = dto.getLotTransactionTransferDTO();
            String targetKey = CalculationBusiness.buildKeyLotTransaction(dto, transferDTO);

            String sourceKey = CalculationBusiness.buildKeyLotTransaction(dto);
            LotMasterDTO sourceDTO = lotMasterDTOByMap.get(sourceKey);
            if (ObjectUtils.isEmpty(sourceDTO)) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot_source, isThrow);
                return;
            }
            if (sourceDTO.getAvailable() <= 0D) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability, isThrow);
                return;
            }

            // Source: Giam ve 0, Luu ban cu + Lich su
            LotMasterDTO oldSourceDTO = MapperUtils.copy(sourceDTO, new LotMasterDTO());
            // Dieu chinh Lot nguon
            adjustLotToZero(sourceDTO);
            processLotMasters.add(sourceDTO);
            processLotHistories.add(LotHistoryDTO.buildHistory(
                    sourceDTO, oldSourceDTO, header, dto,
                    ApplicationConstants.Command.DECREASE.name())
            );

            // Target: Cong so luong, luu ban cu + Lich su
            LotMasterDTO targetDTO = lotMasterDTOByMap.get(targetKey);
            LotMasterDTO oldTargetDTO = null;
            if (ObjectUtils.isEmpty(targetDTO)) {
                // Tao lo dich
                targetDTO = MapperUtils.copy(sourceDTO, new LotMasterDTO());
                String code = generateCode(context, Map.of(GenCodeType.ITEM.getValue(), targetDTO.getItemCode()));
                targetDTO.setCode(code);
                targetDTO.setTransCode(header.getTransCode());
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
                    targetDTO, oldTargetDTO, header, dto, oldSourceDTO.getId(),
                    ApplicationConstants.Command.INCREASE.name())
            );

            // Xu ly Item Site & Item Site History
            String sourceItemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto, false);
            String targetItemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto, true);

            // Xu ly ItemWarehouse & ItemWarehouseHistory
            String sourceItemWarehouseKey = CalculationBusiness.buildKeyItemWarehouseSource(dto);
            String targetItemWarehouseKey = CalculationBusiness.buildKeyItemWarehouseTarget(dto, transferDTO);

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
                        key, header, lotMasterDTO, dto, null,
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
                    header,
                    totalSourceAvailableByMap,
                    totalTargetAvailableByMap,
                    itemSiteDTOByMap,
                    processItemSiteHistories
            );
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Du lieu ItemSite can xu ly
        List<ItemSiteDTO> processItemSites = new ArrayList<>(itemSiteDTOByMap.values());

        result.setValidate(validate);
        result.setItemWarehouses(processItemWarehouses);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(processLotMasters);
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(lotTransactions);
    }

    @Override
    protected void saveBatchOptionAll(Connection connection, RequestContext context, InvHeaderDTO invHeaderDTO, CalculationResult rs, boolean isSync) {
        // Luu du lieu Ton kho
        itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

        if (isSync) {
            // Chua can lam gi
        } else {
            // Cap nhap Header
            invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);
        }
    }

    private void adjustLotToZero(LotMasterDTO lot) {
        lot.setAvailable(0D);
        lot.setStatus(ApplicationConstants.STATUS_INACTIVE);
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
