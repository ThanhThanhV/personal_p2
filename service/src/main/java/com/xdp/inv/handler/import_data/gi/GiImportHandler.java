package com.xdp.inv.handler.import_data.gi;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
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
        boolean isMethodLot = ApplicationConstants.PricingMethod.isSpecificLotSelection(
                transaction.getPricingMethod());

        // Quy doi sang don vi co ban
        BigDecimal baseQuantity = Optional.ofNullable(transaction.getBaseQuantity())
                .orElseGet(() -> Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO));
        String baseUnit = transaction.getUnitBase();
        BigDecimal quantity = Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO);
        transaction.setUnitBase(baseUnit);

        if (ObjectUtils.isNotEmpty(quantity)
                && baseQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            errors.addTransaction(
                    checkId,
                    "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity
            );
        }

        // Ghi nhan tru vao kho
        /*Map<String, BigDecimal> diffQuantityByMap = new HashMap<>();
        String itemWarehouseKey = itemWarehouseService.buildItemWarehouseKey(transaction);
        diffQuantityByMap.put(itemWarehouseKey, baseQuantity);
        ItemWarehouseService.adjustAllocatedItemWarehouse(response.getItemWarehouseDTOMap(), diffQuantityByMap, true);*/

        // Xu ly lo (Thay doi thong tin khi cap nhap thi moi xu ly lai LOT)
        if (isMethodLot) {
            lotService.processUpdateLot(context, true, infoMessages, baseQuantity, baseUnit,
                    header, transaction, transaction.getLotMasterDTOs(), response);
        } else {
            BigDecimal remainQuantity = lotService.processUpdateLot(context, true, infoMessages,
                    transaction, transaction.getPricingMethod(), baseQuantity, header, response);
            if (remainQuantity.compareTo(BigDecimal.ZERO) > 0) {
                errors.addTransaction(
                        checkId,
                        "quantity",
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                );
            }
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            errors.addTransactionErrors(infoMessages);
        }

        try {
            itemWarehouseService.validateAndConsumeAvailableInMemory(
                    response.getItemWarehouseDTOMap(), transaction, baseQuantity);
        } catch (BusinessException failure) {
            ItemWarehouseDTO stock = response.getItemWarehouseDTOMap().get(
                    itemWarehouseService.buildItemWarehouseKey(transaction));
            String location = ObjectUtils.defaultIfNull(transaction.getLocationCode(), "-");
            int hasLocation = transaction.getLocationCode() != null && !transaction.getLocationCode().isBlank() ? 1 : 0;
            if (stock == null) {
                errors.addTransaction(checkId, "available",
                        ApplicationConstants.ValidationCode.gi_import_stock_not_found,
                        transaction.getItemCode(), transaction.getSiteCode(), transaction.getWarehouseCode(),
                        location, baseQuantity.stripTrailingZeros().toPlainString(), baseUnit, "", hasLocation);
            } else {
                BigDecimal available = Optional.ofNullable(stock.getAvailable()).orElse(BigDecimal.ZERO);
                errors.addTransaction(checkId, "available",
                        ApplicationConstants.ValidationCode.gi_import_stock_insufficient,
                        transaction.getItemCode(), transaction.getSiteCode(), transaction.getWarehouseCode(),
                        location, baseQuantity.stripTrailingZeros().toPlainString(), baseUnit,
                        available.stripTrailingZeros().toPlainString(), hasLocation);
            }
        }

        // Dòng đã lỗi tồn/lô thì dừng; lỗi dòng trước không che lỗi Min của dòng hiện tại.
        if (errors.getTransactions().containsKey(checkId)) {
            return;
        }

        ItemDTO itemDTO = response.getItemDTOMap().get(transaction.getItemCode());
        if (response.getStockLimitCheck() != null && itemDTO != null && baseQuantity.signum() > 0) {
            try {
                response.getStockLimitCheck().minimum(transaction, itemDTO, baseQuantity);
            } catch (BusinessException e) {
                errors.addTransactionText(checkId, "quantity", e.getMessage());
                return;
            }
        }

        // Đã thu thập đủ lỗi Min theo dòng; file lỗi không cần gọi thêm biên kế toán.
        if (errors.hasError()) {
            return;
        }

        // Lay du lieu tai khoan
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, header.getTransCode());
        if (transCoaDTO == null) {
            errors.addTransaction(
                    transaction.getCheckId(),
                    "transCode",
                    ApplicationConstants.ValidationCode.inv_accounting_import_validate_not_found_account,
                    header.getTransCode()
            );
            return;
        }

        // Build du lieu tai khoan
        invAccountingService.buildInvAccounting(
                context, header, transaction, itemDTO,
                transCoaDTO, response.getInvAccountingDTOs(), errors,
                response.getPostableAccountCodes()
        );
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            List<InvHeaderDTO> headers,
            IdCollector idCollector,
            RefTransactionResponse response
    ) {
        Set<String> siteCodes = idCollector.getSiteCodes();
        Set<String> itemCodes = idCollector.getItemCodes();
        Set<String> lotCodes = new HashSet<>();

        Set<String> locationCodes = headers.stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseLocationDTO> locations = mdCatalog.locationsByCodes(context, locationCodes);

        Set<String> warehouseCodes = new HashSet<>();

        // Gan du lieu va Validate
        headers.forEach(dto -> {
            dto.getTransactions().forEach(transaction -> {
                if (ObjectUtils.isNotEmpty(transaction.getLotMasterDTOs())) {
                    transaction.getLotMasterDTOs().stream()
                            .map(LotMasterDTO::getCode)
                            .filter(ObjectUtils::isNotEmpty)
                            .forEach(lotCodes::add);
                }

                String locationCode = transaction.getLocationCode();

                if (ObjectUtils.isNotEmpty(transaction.getWarehouseCode())) {
                    warehouseCodes.add(transaction.getWarehouseCode());
                }

                WarehouseLocationDTO location = locations.get(locationCode);
                if (location != null && ObjectUtils.isNotEmpty(location.getWarehouseCode())) {
                    String warehouseCode = location.getWarehouseCode();
                    transaction.setWarehouseCode(warehouseCode);
                    warehouseCodes.add(warehouseCode);
                }
            });
        });

        if (ObjectUtils.isEmpty(lotCodes)) lotCodes.add("#");

        // Load LotMasterDTOs và map
        List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();
        Map<String, LotMasterDTO> lotMasterMap = mdCatalog.readCatalogRows(context, lotMasterRepo
                .getLotMasterDTOsBy(context.getCompanyId(), lotCodes,
                        mdCatalog.itemIdsByCodes(context, itemCodes), mdCatalog.siteIdsByCodes(context, siteCodes),
                        mdCatalog.warehouseIdsByCodes(context, warehouseCodes), 1)).stream()
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getCode,
                        Function.identity(),
                        (a, b) -> a
                ));
        response.setLotMasterDTOs(lotMasterDTOs);
        response.setLotMasterDTOMap(lotMasterMap);

        // Lay du lieu ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);
        response.setItemSiteDTOMap(new HashMap<>(itemSiteByMap));

        // Import chỉ kiểm tra/trừ tạm available trong response; chưa giữ kho ở DB.
        response.setItemWarehouseDTOMap(new HashMap<>(
                itemWarehouseService.getItemWarehouseDTOByMap(
                        context, siteCodes, warehouseCodes, itemCodes)));

        // Lay du lieu Warehouse neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseDTOMap())) {
            Map<String, WarehouseDTO> warehouseDTOMap = mdCatalog.warehousesByCodes(context, warehouseCodes);
            response.setWarehouseDTOMap(new HashMap<>(warehouseDTOMap));
        }

        // Load WarehouseLocation neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseLocationDTOMap())) {
            response.setWarehouseLocationDTOMap(new HashMap<>(locations));
        }
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response) {
        log.info("---> GiImportHandler.saveBatchOtherAll() ---> Init...");

        if (ObjectUtils.isNotEmpty(response.getInvAccountingDTOs())) {
            invAccountingCustomRepo.processSaveAll(
                    connection, context, response.getInvAccountingDTOs());
        }

        // Luu du lieu Giao dich Lot
        List<LotTransactionDTO> lotTransactionDTOs = response.getLotTransactionDTOMap().values().stream().toList();
        lotTransactionCustomRepo.processSaveAll(connection, context, lotTransactionDTOs);
    }

}
