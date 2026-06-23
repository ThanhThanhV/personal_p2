package com.xdp.inv.handler.import_data.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class GiImportHandler extends AbstractImportHandler {

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.GI;
    }

    @Override
    protected void processBusinessTransaction(RequestContext context,
                                              InvHeaderDTO header,
                                              InvTransactionDTO transaction,
                                              RefTransactionResponse response,
                                              ImportErrors errors
    ) {
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();
        Long checkId = transaction.getCheckId();

        // Phuong phap tinh gia dich danh
        boolean isMethodLot = Objects.equals(transaction.getPricingMethod(), ApplicationConstants.PricingMethod.LOT.name());

        // Quy doi sang don vi co ban
        Double baseQuantity = Optional.ofNullable(transaction.getQuantity()).orElse(0.0);
        String baseUnit = transaction.getUnitBase();
        String unit = transaction.getUnit();
        double quantity = Optional.ofNullable(transaction.getQuantity()).orElse(0.0);
        if (!Objects.equals(transaction.getUnit(), transaction.getUnitBase()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = itemExchangeService.convertQuantity(context, transaction.getItemId(), unit, baseUnit, quantity);
        }
        transaction.setUnitBase(baseUnit);

        if (ObjectUtils.isNotEmpty(quantity) && ObjectUtils.isEmpty(baseQuantity) && baseQuantity <= 0) {
            errors.addTransaction(checkId, "quantity", ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity);
        }

        // Ghi nhan tru vao kho
        /*Map<String, Double> diffQuantityByMap = new HashMap<>();
        String itemWarehouseKey = itemWarehouseService.buildItemWarehouseKey(transaction);
        diffQuantityByMap.put(itemWarehouseKey, baseQuantity);
        ItemWarehouseService.adjustAllocatedItemWarehouse(response.getItemWarehouseDTOMap(), diffQuantityByMap, true);*/

        // Xu ly lo (Thay doi thong tin khi cap nhap thi moi xu ly lai LOT)
        if (isMethodLot) {
            lotService.processUpdateLot(context, true, infoMessages, baseQuantity, baseUnit,
                    header, transaction, transaction.getLotMasterDTOs(), response);
        } else {
            double remainQuantity = lotService.processUpdateLot(context, true, infoMessages,
                    transaction, transaction.getPricingMethod(), baseQuantity, header, response);
            if (remainQuantity > 0) {
                errors.addTransaction(checkId, "quantity", ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            errors.addTransactionErrors(infoMessages);
        }

        // Co loi thi dung lai
        if (errors.hasError()) {
            return;
        }

        ItemDTO itemDTO = response.getItemDTOMap().get(transaction.getItemId());

        // Lay du lieu tai khoan
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, header.getTransCode());

        // Build du lieu tai khoan
        invAccountingService.buildInvAccounting(
                context, header, transaction, itemDTO,
                transCoaDTO, response.getInvAccountingDTOs(), errors
        );
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            List<InvHeaderDTO> headers,
            IdCollector idCollector,
            RefTransactionResponse response
    ) {
        Set<Long> siteIds = idCollector.getSiteIds();
        Set<Long> itemIds = idCollector.getItemIds();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        Set<Long> locationIds = headers.stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .map(InvTransactionDTO::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, WarehouseResponse> warehouseResponseByMap = ObjectUtils.isNotEmpty(locationIds)
                ? warehouseService
                .findWarehouseByIds(context, locationIds)
                .collect(Collectors.toMap(WarehouseResponse::getLocationId, Function.identity()))
                : new HashMap<>();

        // Gan du lieu va Validate
        headers.forEach(dto -> {
            dto.getTransactions().forEach(transaction -> {
                if (ObjectUtils.isNotEmpty(transaction.getLotMasterDTOs())) {
                    transaction.getLotMasterDTOs().stream()
                            .map(LotMasterDTO::getId)
                            .filter(ObjectUtils::isNotEmpty)
                            .forEach(lotIds::add);
                }

                Long locationId = transaction.getLocationId();

                WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationId);
                if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                    Long warehouseId = warehouseResponse.getId();
                    transaction.setWarehouseId(warehouseId);
                    warehouseIds.add(warehouseId);
                }
            });
        });

        if (ObjectUtils.isEmpty(lotIds)) lotIds.add(-1L);

        // Load LotMasterDTOs và map
        List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();
        Map<Long, LotMasterDTO> lotMasterMap = lotMasterRepo
                .getLotMasterDTOsBy(context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, 1)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getId,
                        Function.identity(),
                        (a, b) -> a
                ));
        response.setLotMasterDTOs(lotMasterDTOs);
        response.setLotMasterDTOMap(lotMasterMap);

        // Lay du lieu ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);
        response.setItemSiteDTOMap(new HashMap<>(itemSiteByMap));

        // Lay du lieu Warehouse neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseDTOMap())) {
            Map<Long, WarehouseDTO> warehouseDTOMap = warehouseService.getMapDTOByIds(context, warehouseIds);
            response.setWarehouseDTOMap(new HashMap<>(warehouseDTOMap));
        }

        // Load WarehouseLocation neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseLocationDTOMap())) {
            Map<Long, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.getMapByIds(context, locationIds);
            response.setWarehouseLocationDTOMap(new HashMap<>(warehouseLocationDTOMap));
        }
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response) {
        log.info("---> GrImportHandler.saveBatchOtherAll() ---> Init...");

        // Luu du lieu Giao dich Lot
        List<LotTransactionDTO> lotTransactionDTOs = response.getLotTransactionDTOMap().values().stream().toList();
        lotTransactionCustomRepo.processSaveAll(connection, context, lotTransactionDTOs);
    }

}
