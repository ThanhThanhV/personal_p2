package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class BaseGRTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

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

        Set<String> locationCodes = records.stream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = locationCodes.isEmpty()
                ? new HashMap<>()
                : warehouseLocationService.getByCodes(context, locationCodes);
        refResponse.setWarehouseLocationDTOMap(warehouseLocationDTOMap);

        Set<String> warehouseCodes = ConcurrentHashMap.newKeySet();

        // Gan du lieu va Validate
        records.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id < 0) {
                dto.setId(newId);
            }

            String locationCode = dto.getLocationCode();
            WarehouseLocationDTO locDTO = warehouseLocationDTOMap.get(locationCode);
            if (ObjectUtils.isNotEmpty(locDTO)) {
                String warehouseCode = locDTO.getWarehouseCode();
                dto.setWarehouseCode(warehouseCode);
                if (warehouseCode != null) {
                    warehouseCodes.add(warehouseCode);
                }
            }
        });

        // Lay du lieu Warehouse
        if (ObjectUtils.isNotEmpty(warehouseCodes)) {
            refResponse.getWarehouseDTOMap().putAll(warehouseService.findMapByCodes(context, warehouseCodes));
        }
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse, Set<Long> deleteIds) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(refResponse.getInvTransactionDTOMap().values());
        // Xác định một lần; repo gán trạng thái ngay trong lượt bind batch sẵn có.
        Integer workflowStatus = ApplicationConstants.TransactionType.GR_PO.getValue().equals(invHeader.getTransType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(invHeader.getRefType())
                ? invHeader.getStatus() : null;

        // Chi tiet, tong tien va serial cung commit/rollback trong transaction cua processSave.
        Connection connection = null;
        DataSource dataSource = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
            }

            // Xoa du lieu Giao dich
            if (ObjectUtils.isNotEmpty(deleteIds)) {
                invTransactionCustomRepo.deleteByIds(connection, context, deleteIds);
            }

            // Xoa du lieu Tai khoan
            refResponse.getDeleteTransactionIds().addAll(deleteIds);
            if (ObjectUtils.isNotEmpty(refResponse.getDeleteTransactionIds())) {
                invAccountingCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
            }

            // Luu du lieu Account
            if (ObjectUtils.isNotEmpty(refResponse.getInvAccountingDTOs())) {
                invAccountingCustomRepo.processSaveAll(connection, context, refResponse.getInvAccountingDTOs());
            }

            // Xu ly luu Inv Transaction
            if (ObjectUtils.isNotEmpty(invTransactionDTOs)) {
                log.info("---> BaseGRTransactionHandler.persistAll() ---> InvTransactionDTO Size: {}", invTransactionDTOs.size());
                if (workflowStatus != null) {
                    invTransactionCustomRepo.processSaveAll(connection, context, invTransactionDTOs, workflowStatus);
                } else {
                    invTransactionCustomRepo.processSaveAll(connection, context, invTransactionDTOs);
                }
            }

            validateBeforeCommit(context, connection, invHeader, refResponse, deleteIds);

            // Xu ly subclass thuc hien them custom save logic
            postPersist(context, connection, refResponse);

            invHeaderCustomRepo.calculateAmount(connection, context, invHeader);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", BaseGRTransactionHandler.class.getSimpleName(), e.getMessage(), e);
            BusinessException failure = new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_persistence_failed);
            failure.initCause(e);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Cho subclass override neu can xu ly them sau khi batch xong.
     */
    protected void postPersist(RequestContext context, Connection connection, RefTransactionResponse refResponse) throws Exception {
        // Default: Khong lam gi
    }

    protected void validateBeforeCommit(RequestContext context, Connection connection,
                                        InvHeader invHeader, RefTransactionResponse refResponse,
                                        Set<Long> deleteIds) throws Exception {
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
