package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
@Component
public class GRPOTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;
    final InvAccountingRepo invAccountingRepo;

    final SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    public GRPOTransactionHandler(
            TenantManager tenantManager,
            InvHeaderRepo invHeaderRepo,
            InvAccountingRepo invAccountingRepo,
            SharedGrTransactionAPI sharedGrTransactionAPI
    ) {
        super(tenantManager);
        this.invHeaderRepo = invHeaderRepo;
        this.invAccountingRepo = invAccountingRepo;
        this.sharedGrTransactionAPI = sharedGrTransactionAPI;
    }

    public String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    public List<String> getTypes() {
        return List.of("GR-PO");
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            boolean showError,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<InvTransactionDTO> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(records)) {
            return;
        }

        Set<String> refCodes = new HashSet<>();

        // Lay du lieu hien tai
        Map<Long, InvTransactionDTO> invTransactionByMap = refResponse.getInvTransactionDTOMap();
        invTransactionByMap.forEach((id, transactionDTO) -> {
            String refCode = transactionDTO.getRefCode();
            if (ObjectUtils.isNotEmpty(refCode)) {
                refCodes.add(refCode);
            }

            ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(transactionDTO.getItemId(), new ItemDTO());

            // Quy doi so luong
            Double baseQuantity = convertAndValidateQuantity(transactionDTO, itemDTO, showError, infoMessages);
            if (baseQuantity != null && ObjectUtils.isNotEmpty(refCode)) {
                refResponse.getUpdateQuantityOtherMap().merge(refCode, baseQuantity, Double::sum);
            }
        });

        // Du lieu o noi khac neu la GR
        invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), refCodes, invHeader.getId())
                .forEach(transactionDTO -> {
                    String refCode = transactionDTO.getRefCode();
                    Long itemId = transactionDTO.getItemId();

                    ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemId, new ItemDTO());

                    // Quy doi so luong
                    Double baseQuantity = convertAndValidateQuantity(transactionDTO, itemDTO, showError, infoMessages);
                    if (baseQuantity != null && ObjectUtils.isNotEmpty(refCode)) {
                        refResponse.getUpdateQuantityOtherMap().merge(refCode, baseQuantity, Double::sum);
                    }
                });

        List<GrTransactionDTO> grTransactions =
                sharedGrTransactionAPI.getByCodes(context.getCompanyId(), context.getRequester(), refCodes);

        if (ObjectUtils.isNotEmpty(grTransactions)) {
            for (GrTransactionDTO dto : grTransactions) {
                String code = dto.getCode();
                if (code == null) continue;

                BaseTransactionDTO baseDT0 = BaseTransactionDTO
                        .builder()
                        .itemId(dto.getItemId())
                        .unit(dto.getUnit())
                        .quantity(dto.getQuantity())
                        .build();
                refResponse.getBaseTransactionDTOMap().put(code, baseDT0);

                ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                        .itemId(dto.getItemId())
                        .unit(dto.getUnit())
                        .quantity(dto.getQuantity())
                        .build();
                refResponse.getItemBaseDTOMap().put(code, itemBaseDTO);
            }
        }

        Set<Long> locationIds = records.stream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, WarehouseResponse> warehouseResponseByMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(locationIds)) {
            warehouseResponseByMap = warehouseService
                    .findWarehouseByIds(context, locationIds)
                    .collect(Collectors.toMap(WarehouseResponse::getLocationId, Function.identity()));
        }

        Set<Long> warehouseIds = new HashSet<>();

        // Gan du lieu va Validate
        for (InvTransactionDTO dto : records) {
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
        }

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

        // Batch save
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            // Xu ly luu Inv Transaction
            if (ObjectUtils.isNotEmpty(invTransactionDTOs)) {
                CommonUtils.saveBatch(
                        InvTransactionDTO.class.getSimpleName(),
                        invTransactionDTOs.size(),
                        c -> invTransactionCustomRepo.processSaveAll(c, context, invTransactionDTOs),
                        connection,
                        context
                );
            }

            if (ObjectUtils.isNotEmpty(response.getUpdateOtherByMap())) {
                Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(
                        response.getUpdateOtherByMap(), response.getItemBaseDTOMap(), response.getItemDTOMap()
                );
                sharedGrTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
            }

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", GRPOTransactionHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRPOTransactionBusiness(this);
    }

}