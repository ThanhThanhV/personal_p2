package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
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
        Long locationId = transaction.getLocationId();
        if (ObjectUtils.isNotEmpty(locationId)) {
            WarehouseLocationDTO location = response.getWarehouseLocationDTOMap().get(locationId);
            if (ObjectUtils.isNotEmpty(location)) {
                transaction.setLocationType(location.getType());
                if (ObjectUtils.isEmpty(transaction.getLocationPath())) {
                    String pathCode = Optional.ofNullable(location.getPathCode()).orElse("");
                    String locationPath = pathCode.isEmpty()
                            ? location.getCode()
                            : pathCode + "||" + location.getCode();
                    transaction.setLocationPath(locationPath);
                }
            }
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
        Map<Long, WarehouseResponse> warehouseResponseByMap = ObjectUtils.isNotEmpty(idCollector.getLocationIds())
                ? new ConcurrentHashMap<>(
                warehouseService.findWarehouseByIds(context, idCollector.getLocationIds())
                        .collect(Collectors.toMap(WarehouseResponse::getLocationId, Function.identity())))
                : new HashMap<>();

        Set<Long> warehouseIds = ConcurrentHashMap.newKeySet();

        // Gan du lieu va Validate
        headers.forEach(dto -> {
            dto.getTransactions().forEach(transaction -> {
                Long locationId = transaction.getLocationId();

                WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationId);
                if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                    Long warehouseId = warehouseResponse.getId();
                    transaction.setWarehouseId(warehouseId);
                    warehouseIds.add(warehouseId);
                }
            });
        });

        // Lay du lieu Warehouse neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseDTOMap())) {
            Map<Long, WarehouseDTO> warehouseDTOMap = warehouseService.getMapDTOByIds(context, warehouseIds);
            response.setWarehouseDTOMap(new HashMap<>(warehouseDTOMap));
        }

        // Load WarehouseLocation neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseLocationDTOMap())) {
            Map<Long, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.getMapByIds(context, idCollector.getLocationIds());
            response.setWarehouseLocationDTOMap(new HashMap<>(warehouseLocationDTOMap));
        }
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response) {
        log.info("---> GrImportHandler.saveBatchOtherAll() ---> Init...");
    }

}
