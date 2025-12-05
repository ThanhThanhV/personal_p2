package com.xdp.inv.handler.sync_calculation.adjust;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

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
public class AdjustCalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.ADJ.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId())
                .toList();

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
        InvHeaderDTO header = request.getHeader();
        List<InvTransactionDTO> invTransactions = request.getInvTransactions();
        List<InvAccountingDTO> invAccountings = request.getInvAccountings();
        List<LotTransactionDTO> lotTransactions = request.getLotTransactions();

        Map<String, Object> validate = CalculationValidator.validate(
                header, ApplicationConstants.STATUS_NEW, getType(), checkApprovedStatuses, isThrow
        );

        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .invTransactions(invTransactions)
                .invAccountings(invAccountings)
                .lotTransactions(lotTransactions)
                .build();

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, true, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        super.saveBatchAll(context, header, result, true);

        return validate;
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

        boolean isCompany = scmProperties.getCalculate().isCompany(context.getCompanyId());
        boolean allowAdjust = ObjectUtils.isNotEmpty(header.getType())
                && Set.of(
                        ApplicationConstants.AdjustType.AUDIT.getValue(),
                        ApplicationConstants.AdjustType.DIRECT.getValue(),
                        ApplicationConstants.AdjustType.INVOICE.getValue()
                )
                .contains(header.getType());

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
        String command = ApplicationConstants.AdjustmentType.fromCode(header.getTransaction())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Dieu chinh Tang/Giam
        boolean increase = command.equals(ApplicationConstants.Command.INCREASE.name());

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
        List<LotMasterDTO> lotMasterDTOs = isSync
                ? getLotMasterDTOs(context, lotIds)
                : getLotMasterDTOs(context, lotIds, itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasterDTOs)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow);
            result.setValidate(validate);
            return;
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
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow);
                return;
            }

            // Tao ra du lieu cu
            LotMasterDTO oldDTO = LotMasterDTO.copy(dto);

            // Dieu chinh So luong
            double adjustQty = Optional.ofNullable(lotTransactionDTO.getQuantity())
                    .orElse(0D);

            // Dieu chinh Don gia
            double adjustUnitCost = Optional.ofNullable(lotTransactionDTO.getUnitCost())
                    .orElse(0D);
            if (adjustUnitCost > 0) {
                dto.setUnitCost(adjustUnitCost);
            }

            double available = dto.getAvailable() + (adjustQty * (increase ? 1 : -1));

            if (available > 0 && ObjectUtils.isEmpty(dto.getStatus())) {
                dto.setStatus(ApplicationConstants.STATUS_ACTIVE);
            } else if (available < 0) {
                log.error("---> LotAdjustCalculationStrategy().processCalculation() ---> key: {}, available: {}", key, available);
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity, isThrow);
                return;
            }

            // dto.setQuantity(quantity);
            dto.setAvailable(available);
            dto.setTotalAmount(BigDecimal.valueOf(dto.getAvailable() * dto.getUnitCost()));
            dto.setInvHeaderId(header.getId());
            processLotMasters.add(dto);

            // Tao ra du lieu lich su cu va moi (Co the la Tang/Giam)
            LotHistoryDTO newHistoryDTO = CalculationBusiness.buildLotHistory(dto, header, command, increase);
            newHistoryDTO.setQuantity(available);
            newHistoryDTO.setTotalAmount(BigDecimal.valueOf(newHistoryDTO.getQuantity() * newHistoryDTO.getUnitCost()));
            processLotHistories.add(newHistoryDTO);

            // Tao ra Lich su cu se bi Giam
            LotHistoryDTO oldHistoryDTO = CalculationBusiness.buildLotHistory(oldDTO, header, command, false);
            processLotHistories.add(oldHistoryDTO);

            // Xu ly ItemWarehouse
            double adjustQuantity = allowAdjust ? adjustQty : dto.getAvailable();
            String itemWarehouseKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = CalculationBusiness.buildOrUpdateItemWarehouse(itemWarehouseKey, dto, adjustQuantity, itemWareHouseDTOByMap, processItemWarehouseHistories, increase);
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
            ItemSiteDTO itemSiteDTO = CalculationBusiness.buildOrUpdateItemSiteAdjust(
                    context,
                    header.getType(),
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
                    LotTransactionDTO::getTotalAmount,
                    LotTransactionDTO::getStandardCost
            );
            processItemSites.add(itemSiteDTO);
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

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
    public void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult rs,
            boolean isSync
    ) {
        if (isSync) {
            CommonUtils.saveBatch("InvTransaction", rs.getInvTransactions().size(),
                    c -> invTransactionCustomRepo.processSaveAll(c, context, rs.getInvTransactions()),
                    connection, context
            );

            CommonUtils.saveBatch("InvAccounting", rs.getInvTransactions().size(),
                    c -> invAccountingCustomRepo.processSaveAll(c, context, rs.getInvAccountings()),
                    connection, context
            );

            CommonUtils.saveBatch("LotTransaction", rs.getLotTransactions().size(),
                    c -> lotTransactionCustomRepo.processSaveAll(c, context, rs.getLotTransactions()),
                    connection, context
            );

            invHeaderCustomRepo.processSave(connection, context, header);
        } else {
            invHeaderCustomRepo.updateStatus(connection, context, header);
        }
    }

}
