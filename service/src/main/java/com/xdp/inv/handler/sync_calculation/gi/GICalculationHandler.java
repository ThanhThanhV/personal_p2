package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.handler.sync_calculation.gr.GRCalculationHandler;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CommonUtils;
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

/**
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua So luong LotMaster theo Pricing method (AVG, FIFO, LIFO , FEFO)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GICalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu InvTransaction
        List<InvTransactionDTO> invTransactions = invTransactionRepo
                .getInvTransactionDTOsBy(context.getCompanyId(), header.getId(), true)
                .toList();

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId())
                .toList();

        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .invTransactions(invTransactions)
                .lotTransactions(lotTransactions)
                .build();

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, false, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        saveBatchAll(context, header, result, false);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request)) return null;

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

        saveBatchAll(context, header, result, true);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> result = CalculationValidator.validate(
                header, prevStatus, ApplicationConstants.TransactionType.TRN.name(), checkCancelStatuses, isThrow
        );

        // Lay danh sach va Map Item tu LotTransaction
        Map<String, Double> lotTransactionQtyByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Lay danh sach LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId())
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

            String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(tranDTO);

            double qty = Optional.ofNullable(tranDTO.getQuantity()).orElse(0D);
            lotTransactionQtyByMap.merge(itemWarehouseKey, qty, Double::sum);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Xu ly khoi phuc lai so lieu tren ItemWarehouse
        lotTransactionQtyByMap.forEach((itemWarehouseKey, recoverQty) -> {
            ItemWarehouseDTO itemWarehouseDTO = itemWareHouseDTOByMap.get(itemWarehouseKey);
            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.item_warehouse_validate_not_found, isThrow);
                return;
            }

            // Cap nhap lai ton kho
            itemWarehouseDTO.setAllocated(itemWarehouseDTO.getAllocated() - recoverQty);
            // itemWarehouseDTO.setOnHand(itemWarehouseDTO.getOnHand());
            itemWarehouseDTO.setAvailable(itemWarehouseDTO.getOnHand() - itemWarehouseDTO.getAllocated());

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
        DataSource dataSource = getDataSource(context);
        Connection connection = null;
        try {
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWarehouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWarehouses), connection, context);

            // invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GICalculationHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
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

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        // Lay danh sach va Map Item tu LotTransaction
        Map<String, List<LotTransactionDTO>> lotTransactionDTOSiteGroupByMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionDTOWareshouseGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionDTOByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<Long, String> pricingMethodItemByMap = new HashMap<>();

        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(tranDTO.getLotId()).ifPresent(lotIds::add);

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                // Gan cho TransactionDTO
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            }

            String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(tranDTO);

            // Gom group theo key
            lotTransactionDTOWareshouseGroupByMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Group by unit + itemId + siteId
            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, tranDTO);

            // Gom group theo key
            lotTransactionDTOSiteGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());
            pricingMethodItemByMap.put(tranDTO.getItemId(), tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionDTOByMap.put(itemSiteKey, tranDTO);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);

        // Neu nguon la app scm_po_service thi check theo kieu khac
        boolean checkApp = false;
        if (ObjectUtils.isNotEmpty(header.getApplication())) {
            ApplicationConstants.Application app = ApplicationConstants.Application.fromValue(header.getApplication());
            checkApp = app == ApplicationConstants.Application.scm_po_service;
        }

        // Map thong tin LotMasterDTO theo key: unit + itemId + siteId + warehouseId
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = checkApp
                ? getLotMasterDTOGroupByMap(context, lotIds)
                : getLotMasterDTOGroupByMap(context, Set.of(-1L), itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasterDTOGroupByMap)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow);
            result.setValidate(validate);
            return;
        }

        // Xu ly InvTransaction de tinh gia trung binh
        lotTransactionDTOSiteGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = CalculationBusiness.buildOrUpdateItemSiteForGI(
                    context,
                    itemSiteKey,
                    header,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastLotTransactionDTOByMap,
                    list,
                    processItemSiteHistories,
                    LotTransactionDTO::getQuantity,
                    LotTransactionDTO::getUnitCost,
                    LotTransactionDTO::getStandardCost,
                    LotTransactionDTO::getInvTransactionId
            );
            processItemSites.add(itemSiteDTO);
        });

        // Xu ly tru so luong tren cac Lot theo phuong phap...
        Map<Long, LotMasterDTO> updateLotMasterDTOByMap = new HashMap<>();
        lotTransactionDTOWareshouseGroupByMap.forEach((itemWarehouseKey, listDTO) -> {
            List<LotMasterDTO> listLotMasterDTO = lotMasterDTOGroupByMap.getOrDefault(itemWarehouseKey, new ArrayList<>());
            if (ObjectUtils.isEmpty(listLotMasterDTO)) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow);
                return;
            }

            // Dong bo tu ben khac khong can xu ly Warehouse
            if (isSync) {
                for (LotTransactionDTO dto : listDTO) {
                    CalculationBusiness.processTransactionDTO(
                            dto, listLotMasterDTO, header, itemWarehouseKey, isSync,
                            processLotHistories, pricingMethodItemByMap, updateLotMasterDTOByMap
                    );
                }
            } else {
                // Tao ra lich su truoc khi thay doi
                // processItemWarehouseHistories.add(CalculationBusiness.buildItemWarehouseHistory(itemWarehouseDTO, true));

                double totalQty = 0D;
                for (LotTransactionDTO dto : listDTO) {
                    totalQty += Optional.ofNullable(dto.getQuantity()).orElse(0D);
                    CalculationBusiness.processTransactionDTO(
                            dto, listLotMasterDTO, header, itemWarehouseKey, isSync,
                            processLotHistories, pricingMethodItemByMap, updateLotMasterDTOByMap
                    );

                    // Item Warehouse se bi giu khi tao
                    ItemWarehouseDTO itemWarehouseDTO = itemWareHouseDTOByMap.get(itemWarehouseKey);
                    if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                        ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.item_warehouse_validate_not_found, isThrow);
                        return;
                    }
                    ItemWarehouseDTO oldItemWarehouseDTO = MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());

                    itemWarehouseDTO.setAllocated(itemWarehouseDTO.getAllocated() - totalQty);
                    itemWarehouseDTO.setOnHand(itemWarehouseDTO.getOnHand() - totalQty);
                    itemWarehouseDTO.setAvailable(itemWarehouseDTO.getOnHand() - itemWarehouseDTO.getAllocated());

                    // Tao ra lich su sau khi thay doi
                    processItemWarehouseHistories.add(ItemWarehouseHistoryDTO.buildHistory(header, dto, itemWarehouseDTO, oldItemWarehouseDTO));

                    // Gan lai du lieu duoc cap nhap
                    itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
                }
            }
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

        // Du lieu LotMaster can xu ly
        List<LotMasterDTO> processLotMasters = new ArrayList<>(updateLotMasterDTOByMap.values());

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        result.setValidate(validate);
        result.setItemWarehouses(processItemWarehouses);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(processLotMasters);
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(lotTransactions);
    }

    protected void saveBatchAll(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult rs,
            boolean isSync
    ) {
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            CommonUtils.saveBatch("ItemSite", rs.getItemSites().size(),
                    c -> itemSiteCustomRepo.processSaveAll(c, context, rs.getItemSites()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemSiteHistory", rs.getItemSiteHistories().size(),
                    c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, rs.getItemSiteHistories()),
                    connection, context
            );

            CommonUtils.saveBatch("LotMaster", rs.getLots().size(),
                    c -> lotMasterCustomRepo.processSaveAll(c, context, rs.getLots()),
                    connection, context
            );

            CommonUtils.saveBatch("LotHistory", rs.getLotHistories().size(),
                    c -> lotHistoryCustomRepo.processSaveAll(c, context, rs.getLotHistories()),
                    connection, context
            );

            if (isSync) {
                CommonUtils.saveBatch("InvTransaction", rs.getInvTransactions().size(),
                        c -> invTransactionCustomRepo.processSaveAll(c, context, rs.getInvTransactions()),
                        connection, context
                );
                CommonUtils.saveBatch("LotTransaction", rs.getLotTransactions().size(),
                        c -> lotTransactionCustomRepo.processSaveAll(c, context, rs.getLotTransactions()),
                        connection, context
                );
                CommonUtils.saveBatch("InvAccounting", rs.getInvAccountings().size(),
                        c -> invAccountingCustomRepo.processSaveAll(c, context, rs.getInvAccountings()),
                        connection, context
                );

                // Tong tien
                BigDecimal totalAmount = rs.getInvTransactions().stream()
                        .map(InvTransactionDTO::getTotalAmount)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                header.setTotalAmount(totalAmount.doubleValue());

                invHeaderCustomRepo.processSave(connection, context, header);
            } else {
                CommonUtils.saveBatch("ItemWarehouse", rs.getItemWarehouses().size(),
                        c -> itemWarehouseCustomRepo.processSaveAll(c, context, rs.getItemWarehouses()),
                        connection, context
                );

                CommonUtils.saveBatch("ItemWarehouseHistory", rs.getItemWarehouseHistories().size(),
                        c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, rs.getItemWarehouseHistories()),
                        connection, context
                );

                invHeaderCustomRepo.updateStatus(connection, context, header);
            }

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GRCalculationHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

}
