package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Component
public class GrImportHandler extends AbstractImportHandler {

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.GR;
    }

    @Override
    protected void processBusinessTransaction(RequestContext context,
                                              InvHeaderDTO header,
                                              InvTransactionDTO transaction,
                                              RefTransactionResponse response,
                                              ImportErrors errors
    ) {
        ItemDTO itemDTO = response.getItemDTOMap().get(transaction.getItemCode());
        BusinessException lotPolicyError = lotAssignmentPolicyService
                .applyImportDraftPolicy(itemDTO, header.getTransDate(), transaction, response.getReceiptCatalogs());
        if (lotPolicyError != null) {
            errors.addTransactionText(transaction.getCheckId(), "selectedLotCatalogId",
                    MessageContext.getMessage(lotPolicyError.getMessage(), lotPolicyError.getArgs()));
            return;
        }

        String locationCode = transaction.getLocationCode();
        if (ObjectUtils.isNotEmpty(locationCode)) {
            WarehouseLocationDTO location = response.getWarehouseLocationDTOMap().get(locationCode);
            if (ObjectUtils.isNotEmpty(location)) {
                transaction.setLocationType(location.getType());
            } else {
                WarehouseDTO warehouse = response.getWarehouseDTOMap().get(locationCode);
                if (warehouse != null && ObjectUtils.isNotEmpty(warehouse.getCode())) {
                    transaction.setLocationType(warehouse.getType());
                }
            }
        }

        try {
            ReceiptExpiryPolicy.capture(transaction, null, itemDTO, header.getNullableTransDate());
            response.getReceiptCatalogs().validateDates(transaction, header.getNullableTransDate());
            ReceiptExpiryPolicy.validateDates(transaction, header.getNullableTransDate(), context.getRequestTime());
        } catch (BusinessException exception) {
            errors.addTransactionText(transaction.getCheckId(), "expiredAt",
                    MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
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
            RefTransactionResponse response) {
        // Khóa Item để toàn bộ file import dùng cùng phiên bản cấu hình trong transaction.
        Set<Long> expiryItemIds = response.getItemDTOMap().values().stream()
                .map(ItemDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (!expiryItemIds.isEmpty()) {
            StaticContextAccessor.getBean(RedisLockService.class)
                    .acquireItemLocksUntilTransactionCompletion(expiryItemIds.stream()
                            .map(id -> RedisLockService.LockKeyBuilder.itemId(context.getCompanyId(), id)).sorted()
                            .toList());
            itemService.findMapByIds(
                            context, expiryItemIds).values()
                    .forEach(item -> response.getItemDTOMap().put(item.getCode(), item));
        }
        Set<String> locationCodes = headers.stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseResponse> warehouseResponseByMap;
        if (ObjectUtils.isNotEmpty(locationCodes)) {
            try (Stream<WarehouseResponse> stream = warehouseLocationService.findWarehouseByCodes(context, locationCodes)) {
                warehouseResponseByMap = new ConcurrentHashMap<>(stream.collect(
                        Collectors.toMap(WarehouseResponse::getLocationCode, Function.identity(), (a, b) -> a)));
            }
        } else {
            warehouseResponseByMap = new HashMap<>();
        }

        Set<String> warehouseCodes = ConcurrentHashMap.newKeySet();

        // Gan du lieu va Validate
        headers.forEach(dto -> {
            dto.getTransactions().forEach(transaction -> {
                String locationCode = transaction.getLocationCode();

                WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationCode);
                if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                    String warehouseCode = warehouseResponse.getCode();
                    transaction.setWarehouseCode(warehouseCode);
                    warehouseCodes.add(warehouseCode);
                }
            });
        });

        // Lay du lieu Warehouse neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseDTOMap())) {
            Map<String, WarehouseDTO> warehouseDTOMap = warehouseService.findByCodes(context, warehouseCodes).stream()
                    .collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity(), (a, b) -> a));
            response.setWarehouseDTOMap(new HashMap<>(warehouseDTOMap));
        }

        // Load WarehouseLocation neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseLocationDTOMap())) {
            Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.findMapByCodes(context, locationCodes);
            response.setWarehouseLocationDTOMap(new HashMap<>(warehouseLocationDTOMap));
        }
        response.setReceiptCatalogs(lotAssignmentPolicyService.prepareDraftCatalogs(context,
                headers.stream().map(InvHeaderDTO::getTransactions).filter(Objects::nonNull)
                        .flatMap(List::stream).toList(), response.getItemDTOMap().values(), true));
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response) {
        log.info("---> GrImportHandler.saveBatchOtherAll() ---> Init...");
        if (ObjectUtils.isNotEmpty(response.getInvAccountingDTOs())) {
            invAccountingCustomRepo.processSaveAll(
                    connection, context, response.getInvAccountingDTOs());
        }
    }

}
