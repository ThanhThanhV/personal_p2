package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.dto.erp.TransCoaDTO;
import com.xdp.inv.dto.md.TransactionTypeDetailDto;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        ItemDTO itemDTO = response.getItemDTOMap().get(transaction.getItemId());

        // Lay du lieu tai khoan
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, header.getTransCode());

        // Build du lieu tai khoan
        invAccountingService.buildInvAccounting(context, header, transaction, itemDTO, transCoaDTO, response.getInvAccountingDTOs());

        // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
        response.getInvTransactionDTOMap().put(transaction.getId(), transaction);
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
        headers.parallelStream().forEach(dto -> {
            dto.getTransactions().forEach(transaction -> {
                Long locationId = transaction.getLocationId();
                if (ObjectUtils.isNotEmpty(locationId)) {
                    warehouseIds.add(locationId);
                }

                WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationId);
                if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                    Long warehouseId = warehouseResponse.getId();
                    transaction.setWarehouseId(warehouseId);
                    warehouseIds.add(warehouseId);
                }
            });
        });

        // Lay du lieu Warehouse
        if (ObjectUtils.isNotEmpty(warehouseIds)) {
            Map<Long, WarehouseDTO> warehouseDTOMap = warehouseService.getMapDTOByIds(context, warehouseIds);
            response.setWarehouseDTOMap(new ConcurrentHashMap<>(warehouseDTOMap));
        } else {
            response.setWarehouseDTOMap(Map.of());
        }
    }

}
