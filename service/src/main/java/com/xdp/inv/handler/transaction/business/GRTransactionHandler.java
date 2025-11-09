package com.xdp.inv.handler.transaction.business;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TransactionTotalDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class GRTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;
    final InvAccountingRepo invAccountingRepo;

    protected String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    protected void enrichReferences(RequestContext context, IdCollector ids, RefTransactionResponse refResponse, List<InvTransactionDTO> records) {
        Set<Long> locationIds = records.stream().map(InvTransactionDTO::getLocationId).collect(Collectors.toSet());
        Map<Long, WarehouseResponse> warehouseResponseByMap = warehouseService
                .findWarehouseByIds(context, locationIds)
                .collect(Collectors.toMap(WarehouseResponse::getLocationId, Function.identity()));

        Set<Long> warehouseIds = new HashSet<>();

        // Gan du lieu va Validate
        records.parallelStream().forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id < 0) {
                dto.setId(newId);
            }

            Long locationId = dto.getLocationId();
            if (ObjectUtils.isNotEmpty(locationId)) {
                warehouseIds.add(locationId);
            }

            WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationId);
            if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                Long warehouseId = warehouseResponse.getId();
                dto.setWarehouseId(warehouseId);
                warehouseIds.add(warehouseId);
            }
        });

        // Lay du lieu Warehouse
        Map<Long, WarehouseDTO> warehouseDTOByMap = warehouseService.getMapDTOByIds(context, warehouseIds);
        refResponse.setWarehouseDTOMap(warehouseDTOByMap);
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, BusinessTransactionResponse response, Set<Long> deleteIds) {
        if (ObjectUtils.isNotEmpty(deleteIds)) {
            invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
            invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteIds);
        }

        // Lay invTransactionDTOs map tu refResponse
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(response.getInvTransactionDTOMap().values());

        // Tinh tong
        TransactionTotalDTO totalDTO = calculateTotals(invHeader, invTransactionDTOs);
        invHeader.setTotalAmount(totalDTO.getTotalAmount().doubleValue());

        // Luu InvHeader
        invHeaderRepo.save(invHeader);
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRTransactionBusiness(this);
    }

}