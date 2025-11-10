package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TransactionTotalDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class BaseGRTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvTransactionRepo invTransactionRepo;
    final InvAccountingRepo invAccountingRepo;

    final WarehouseService warehouseService;
    final DataSource dataSource;

    protected BaseGRTransactionHandler(
            TenantManager tenantManager,
            InvHeaderRepo invHeaderRepo,
            LotTransactionRepo lotTransactionRepo,
            InvTransactionRepo invTransactionRepo,
            InvAccountingRepo invAccountingRepo,
            WarehouseService warehouseService,
            DataSource dataSource
    ) {
        super(tenantManager);
        this.invHeaderRepo = invHeaderRepo;
        this.lotTransactionRepo = lotTransactionRepo;
        this.invTransactionRepo = invTransactionRepo;
        this.invAccountingRepo = invAccountingRepo;
        this.warehouseService = warehouseService;
        this.dataSource = dataSource;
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
        if (ObjectUtils.isEmpty(records)) return;

        // Xy ly Other References (GI-SO)
        enrichOtherReferences(context, showError, invHeader, idCollector, refResponse, records, infoMessages);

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
    @Transactional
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

            // Xu ly subclass thuc hien them custom save logic
            postPersist(context, connection, response);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", GRTransactionHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Cho subclass override neu can xu ly them sau khi batch xong.
     */
    protected void postPersist(RequestContext context, Connection connection, BusinessTransactionResponse response) throws Exception {
        // Default: Khong lam gi
    }

    protected void enrichOtherReferences(
            RequestContext context,
            boolean showError,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<InvTransactionDTO> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Mac dinh trong, child override khi can
    }

}
