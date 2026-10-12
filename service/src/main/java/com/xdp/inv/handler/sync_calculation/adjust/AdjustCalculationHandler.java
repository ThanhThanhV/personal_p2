package com.xdp.inv.handler.sync_calculation.adjust;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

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
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class AdjustCalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Autowired
    private SerialFacade serialFacade;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.ADJ.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, isAuditAdjustment(header) ? header.getTransaction() : getType(), checkApprovedStatuses, isThrow
        );
        // Guard kiểm kê dùng transaction thực tế; DIRECT/INVOICE giữ contract validation hiện hành.
        if ("error".equals(validate.get("status"))) return validate;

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

        // Serial va ton kho cung transaction; serial loi thi rollback ca lan phe duyet.
        serialFacade.approve(context, header);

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
        if ("error".equals(validate.get("status"))) return validate;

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

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSourceOther,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();
        boolean auditAdjustment = isAuditAdjustment(header);

        if (ObjectUtils.isEmpty(lotTransactions)) {
            result.setValidate(ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow));
            return;
        }

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        boolean allowAdjust = ObjectUtils.isNotEmpty(header.getType())
                && Set.of(
                        ApplicationConstants.AdjustType.AUDIT.getValue(),
                        ApplicationConstants.AdjustType.DIRECT.getValue(),
                        ApplicationConstants.AdjustType.INVOICE.getValue()
                )
                .contains(header.getType());

        Map<String, List<LotTransactionDTO>> lotTransactionDTOGroupByMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<String, BigDecimal> totalAvailableByMap = new HashMap<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = lotTransactions.stream().map(LotTransactionDTO::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();

        // Lay command tu transCode
        String command = ApplicationConstants.AdjustmentType.fromCode(header.getTransaction())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Dieu chinh Tang/Giam
        boolean increase = command.equals(ApplicationConstants.Command.INCREASE.name());

        Map<Long, ItemDTO> items = itemService.findMapByIds(context, itemIds);
        for (LotTransactionDTO tranDTO : lotTransactions) {
            ItemDTO item = items.get(tranDTO.getItemId());
            if (item != null && Objects.equals(item.getStatus(), ApplicationConstants.ENTITY_INACTIVE)) {
                result.setValidate(ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.item_validate_inactive, isThrow, item.getCode()));
                return;
            }
            Map<String, Object> unitValidation =
                    validateAndNormalizeCalculationUnit(tranDTO, validate, isThrow);
            if ("error".equals(unitValidation.get("status"))) {
                result.setValidate(unitValidation);
                return;
            }

            Optional.ofNullable(tranDTO.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getLocationId()).ifPresent(locationIds::add);

            // Neu la giam, ma trong he thong la so - thi ghi nhan lai so duong de tinh toan
            if (!increase) {
                tranDTO.setQuantity(
                        MapUtils.safe(tranDTO.getQuantity()).abs()
                );
            }

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                // Gan cho TransactionDTO
                BigDecimal baseQuantity = itemExchangeService.convertQuantity(
                        tranDTO.getItemId(), tranDTO.getUnit(),
                        tranDTO.getUnitBase(), tranDTO.getQuantity(), item);
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            } else if (tranDTO.getUnitBase() != null && itemExchangeService != null) {
                itemExchangeService.convertQuantity(
                        tranDTO.getItemId(), tranDTO.getUnit(),
                        tranDTO.getUnitBase(), tranDTO.getQuantity(), item);
            }

            // Group by unit + itemId + siteId
            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, tranDTO);

            lotTransactionDTOGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionByMap.put(itemSiteKey, tranDTO);

            // Map theo lotId + itemId + siteId + warehouseId + locationId
            String lotTransactionKey = CalculationBusiness.buildKeyLotTransaction(tranDTO);
            if (auditAdjustment) {
                lotTransactionMap.computeIfAbsent(lotTransactionKey, ignored -> new ArrayList<>()).add(tranDTO);
            } else {
                // Chưa thay đổi policy nhiều movement của DIRECT/INVOICE trong bản sửa kiểm kê.
                lotTransactionMap.put(lotTransactionKey, List.of(tranDTO));
            }
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, locationIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap =
                itemSiteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds);

        // Lay danh sach LotMaster can dieu chinh
        List<LotMasterDTO> lotMasterDTOs =
                new ArrayList<>(lotService.getLotMasterDTOByIds(context, lotIds).values());

        if (ObjectUtils.isEmpty(lotMasterDTOs)) {
            result.setValidate(ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow));
            return;
        }

        // Phải resolve đủ mọi movement: không duyệt một phần rồi trừ toàn bộ quantity ở ItemSite.
        Set<String> resolvedLotKeys = new HashSet<>();
        lotMasterDTOs.forEach(lot -> resolvedLotKeys.add(CalculationBusiness.buildKeyLotMaster(lot)));
        if (auditAdjustment && !resolvedLotKeys.containsAll(lotTransactionMap.keySet())) {
            result.setValidate(ValidateUtils.handleError(validate,
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow));
            return;
        }

        if (auditAdjustment && !increase) {
            // Cộng tất cả lô cùng bucket trước khi kiểm tra, tránh từng dòng đủ nhưng tổng phiếu vượt tồn.
            // Điều chỉnh kiểm kê không tiêu thụ reservation của phiếu khác: allocated phải được giữ nguyên.
            Map<String, BigDecimal> requiredByWarehouse = new HashMap<>();
            for (LotTransactionDTO row : lotTransactions) {
                requiredByWarehouse.merge(CalculationBusiness.buildKeyItemWarehouse(row),
                        MapUtils.safe(row.getQuantity()), BigDecimal::add);
            }
            for (Map.Entry<String, BigDecimal> entry : requiredByWarehouse.entrySet()) {
                ItemWarehouseDTO warehouse = itemWareHouseDTOByMap.get(entry.getKey());
                BigDecimal onHand = warehouse == null ? BigDecimal.ZERO : MapUtils.safe(warehouse.getOnHand());
                BigDecimal allocated = warehouse == null ? BigDecimal.ZERO : MapUtils.safe(warehouse.getAllocated());
                if (warehouse == null || onHand.subtract(entry.getValue()).signum() < 0
                        || onHand.subtract(allocated).subtract(entry.getValue()).signum() < 0) {
                    result.setValidate(ValidateUtils.handleError(validate,
                            ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough, isThrow));
                    return;
                }
            }
        }

        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();

        // Xu ly tung Lot
        for (LotMasterDTO dto : lotMasterDTOs) {
            String key = CalculationBusiness.buildKeyLotMaster(dto);
            List<LotTransactionDTO> movements = lotTransactionMap.get(key);
            if (ObjectUtils.isEmpty(movements)) {
                result.setValidate(ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow));
                return;
            }

            // Một lô có thể có nhiều dòng điều chỉnh: tính tuần tự và giữ lịch sử từng movement.
            for (LotTransactionDTO tranDTO : movements) {
                // Tao ra du lieu cu
                LotMasterDTO oldDTO = LotMasterDTO.copy(dto);

                // Dieu chinh So luong
                BigDecimal adjustQty = Optional.ofNullable(tranDTO.getQuantity())
                        .orElse(BigDecimal.ZERO);

                // Dieu chinh Don gia
                BigDecimal adjustUnitCost = Optional.ofNullable(tranDTO.getUnitCost())
                        .orElse(BigDecimal.ZERO);

                // Điều chỉnh tăng cập nhật lớp giá bằng đúng giá thực tế của chứng từ.
                if (increase && adjustUnitCost.compareTo(BigDecimal.ZERO) > 0) {
                    dto.setUnitCost(adjustUnitCost);
                }

                BigDecimal available = increase
                        ? MapUtils.safe(dto.getAvailable()).add(adjustQty)
                        : MapUtils.safe(dto.getAvailable()).subtract(adjustQty);

                if (available.compareTo(BigDecimal.ZERO) > 0 && ObjectUtils.isEmpty(dto.getStatus())) {
                    dto.setStatus(ApplicationConstants.STATUS_ACTIVE);
                } else if (available.compareTo(BigDecimal.ZERO) == 0) {
                    dto.setStatus(ApplicationConstants.STATUS_INACTIVE);
                } else if (available.compareTo(BigDecimal.ZERO) < 0) {
                    log.error("---> LotAdjustCalculationStrategy().processCalculation() ---> key: {}, available: {}", key, available);
                    result.setValidate(ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity, isThrow));
                    return;
                }

                // dto.setQuantity(quantity);
                dto.setAvailable(available);
                dto.setTotalAmount(
                        MapUtils.safe(dto.getAvailable())
                                .multiply(MapUtils.safe(dto.getUnitCost()))
                );

                // Tao lich su
                processLotHistories.add(LotHistoryDTO.buildHistory(dto, oldDTO, header, tranDTO, command));

                // Xu ly ItemWarehouse
                BigDecimal adjustQuantity = allowAdjust ? adjustQty : MapUtils.safe(dto.getAvailable());
                String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(dto);
                ItemWarehouseDTO itemWarehouseDTO = CalculationBusiness.processItemWarehouse(
                        itemWarehouseKey, header, dto, tranDTO, adjustQuantity, itemWareHouseDTOByMap,
                        processItemWarehouseHistories, increase
                );
                itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
            }

            // Chỉ lưu master một lần theo số dư cuối; không cộng lặp số dư lô vào ItemSite.
            processLotMasters.add(dto);

            // Update totalAvailableByMap
            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto);
            BigDecimal newAvailable = MapUtils.safe(dto.getAvailable());
            totalAvailableByMap.merge(itemSiteKey, newAvailable, BigDecimal::add);
        }

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Xu ly InvTransaction de tinh gia trung binh
        lotTransactionDTOGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = CalculationBusiness.processItemSiteForAdjust(
                    context,
                    header,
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
                    LotTransactionDTO::getUnitCostAtTime,
                    LotTransactionDTO::getTotalAmount,
                    LotTransactionDTO::getStandardCost,
                    LotTransactionDTO::getInvTransactionId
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

    private static boolean isAuditAdjustment(InvHeaderDTO header) {
        return header != null && ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(header.getType());
    }

    @Override
    public void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult rs,
            boolean isSourceOther
    ) {
        // Luu du lieu Ton kho
        itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

        if (isSourceOther) {
            // Luu du lieu Giao dich
            invTransactionCustomRepo.processSaveAll(connection, context, rs.getInvTransactions());

            // Luu du lieu Giao dich LOT
            lotTransactionCustomRepo.processSaveAll(connection, context, rs.getLotTransactions());

            // Luu du lieu Tai khoan
            invAccountingCustomRepo.processSaveAll(connection, context, rs.getInvAccountings());

            invHeaderCustomRepo.processSave(connection, context, header);
        } else {
            invHeaderCustomRepo.updateStatus(connection, context, header);
        }
    }

}
