package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Component
public abstract class BaseGITransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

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

        Set<String> siteCodes = idCollector.getSiteCodes();
        Set<String> itemCodes = idCollector.getItemCodes();
        Set<String> lotCodes = ConcurrentHashMap.newKeySet();
        Set<String> warehouseCodes = ConcurrentHashMap.newKeySet();
        Set<Long> invTransactionIds = ConcurrentHashMap.newKeySet();

        Set<String> locationCodes = records.stream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseResponse> warehouseLocationResByMap;
        if (ObjectUtils.isNotEmpty(locationCodes)) {
            try (Stream<WarehouseResponse> stream = warehouseLocationService.findWarehouseByCodes(context, locationCodes)) {
                warehouseLocationResByMap = stream.collect(
                        Collectors.toMap(WarehouseResponse::getLocationCode, Function.identity()));
            }
        } else {
            warehouseLocationResByMap = new HashMap<>();
        }

        // Gan ID, collect lot IDs
        records.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0) invTransactionIds.add(id);
            else dto.setId(newId);

            if (ObjectUtils.isNotEmpty(dto.getLotMasterDTOs())) {
                dto.getLotMasterDTOs().stream()
                        .map(LotMasterDTO::getCode)
                        .filter(ObjectUtils::isNotEmpty)
                        .forEach(lotCodes::add);
            }

            if (ObjectUtils.isNotEmpty(dto.getWarehouseCode())) {
                warehouseCodes.add(dto.getWarehouseCode());
            }

            String locationCode = dto.getLocationCode();

            WarehouseResponse warehouseResponse = warehouseLocationResByMap.get(locationCode);
            if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                String warehouseCode = warehouseResponse.getCode();
                dto.setWarehouseCode(warehouseCode);
                warehouseCodes.add(warehouseCode);
            }
        });

        if (ObjectUtils.isEmpty(lotCodes)) lotCodes.add("#");

        // Load LotMasterDTOs và map
        List<LotMasterDTO> lotMasterDTOs = new CopyOnWriteArrayList<>();
        Map<String, LotMasterDTO> lotMasterMap = lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotCodes, itemCodes, siteCodes, warehouseCodes, ApplicationConstants.STATUS_ACTIVE)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getCode,
                        Function.identity(),
                        (a, b) -> a
                ));
        refResponse.setLotMasterDTOs(lotMasterDTOs);
        refResponse.setLotMasterDTOMap(lotMasterMap);

        // Load ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);
        refResponse.setItemSiteDTOMap(new ConcurrentHashMap<>(itemSiteByMap));

        // Draft GI phải kiểm tra tồn khả dụng; allocation thật chỉ tạo khi startRequest.
        refResponse.setItemWarehouseDTOMap(new ConcurrentHashMap<>(
                itemWarehouseService.getItemWarehouseDTOByMap(
                        context, siteCodes, warehouseCodes, itemCodes)));

        // Load Warehouse
        Map<String, WarehouseDTO> warehouseDTOMap = warehouseService.findMapByCodes(context, warehouseCodes);
        refResponse.setWarehouseDTOMap(warehouseDTOMap);

        // Load WarehouseLocation
        Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.getByCodes(context, locationCodes);
        refResponse.setWarehouseLocationDTOMap(warehouseLocationDTOMap);
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse, Set<Long> deleteIds) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(refResponse.getInvTransactionDTOMap().values());
        List<LotTransactionDTO> lotTransactionDTOs = new ArrayList<>(refResponse.getLotTransactionDTOMap().values());
        // List<ItemWarehouseDTO> itemWarehouseDTOs = new ArrayList<>(refResponse.getItemWarehouseDTOMap().values());

        // TX STRATEGY:
        // - getDataSource() trả về Spring RoutingDataSource (cùng instance với JpaTransactionManager).
        // - DataSourceUtils.getConnection() sẽ TÁI SỬ DỤNG connection đang bị bind bởi Spring TX hiện tại
        //   (nếu có), thay vì tạo connection mới.
        // - isConnectionTransactional() = true  → đang nằm trong Spring TX bên ngoài (caller có @Transactional)
        //                                         → localTransaction = false → KHÔNG setAutoCommit / commit thủ công,
        //                                           để Spring TX quản lý commit/rollback cho toàn bộ unit of work.
        // - isConnectionTransactional() = false → KHÔNG có Spring TX bên ngoài (gọi trực tiếp, không qua proxy)
        //                                         → localTransaction = true  → tự quản lý commit/rollback thủ công.
        //
        // LÝ DO PHẢI LÀM VẬY:
        // Trước đây code hardcode setAutoCommit(false) + connection.commit() → persistAll() luôn commit
        // ngay lập tức, độc lập với TX bên ngoài. Hậu quả: nếu caller rollback (exception sau persistAll),
        // inv_transaction / lot_transaction đã commit rồi không thể hoàn tác → dữ liệu không nhất quán.
        DataSource dataSource = null;
        Connection connection = null;
        boolean localTransaction = false;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            localTransaction = !DataSourceUtils.isConnectionTransactional(connection, dataSource);

            if (localTransaction) {
                connection.setAutoCommit(false);
            }

            if (ObjectUtils.isNotEmpty(deleteIds)) {
                invTransactionCustomRepo.deleteByIds(connection, context, deleteIds);
            }

            refResponse.getDeleteTransactionIds().addAll(deleteIds);
            if (ObjectUtils.isNotEmpty(refResponse.getDeleteTransactionIds())) {
                lotTransactionCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
                invAccountingCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
            }

            // Luu du lieu Account
            if (ObjectUtils.isNotEmpty(refResponse.getInvAccountingDTOs())) {
                invAccountingCustomRepo.processSaveAll(connection, context, refResponse.getInvAccountingDTOs());
            }

            if (ObjectUtils.isNotEmpty(invTransactionDTOs)) {
                log.info("---> BaseGITransactionHandler.persistAll() ---> InvTransactionDTO Size: {}", invTransactionDTOs.size());
                invTransactionCustomRepo.processSaveAll(connection, context, invTransactionDTOs);
            }

            if (ObjectUtils.isNotEmpty(lotTransactionDTOs)) {
                log.info("---> BaseGITransactionHandler.persistAll() ---> LotTransactionDTO Size: {}", lotTransactionDTOs.size());
                lotTransactionCustomRepo.processSaveAll(connection, context, lotTransactionDTOs);
            }

            validateBeforeCommit(
                    context, connection, invHeader, refResponse,
                    deleteIds == null ? Set.of() : deleteIds);

            /*if (ObjectUtils.isNotEmpty(itemWarehouseDTOs)) {
                CommonUtils.saveBatch(
                        "ItemWarehouseDTO",
                        itemWarehouseDTOs.size(),
                        c -> itemWarehouseCustomRepo.processSaveAll(c, context, itemWarehouseDTOs),
                        connection,
                        context
                );
            }*/

            // Tinh tong
            // TransactionTotalDTO totalDTO = calculateTotals(invHeader, invTransactionDTOs);
            // invHeader.setTotalAmount(totalDTO.getTotalAmount().doubleValue());

            // Xu ly subclass thuc hien them custom save logic
            postPersist(context, connection, refResponse);

            if (localTransaction) {
                connection.commit();
            }
        } catch (Exception e) {
            if (localTransaction && connection != null) {
                try {
                    connection.rollback();
                } catch (Exception rollbackEx) {
                    log.error("---> {}.persistAll() ---> Rollback failed: {}", this.getClass().getSimpleName(), rollbackEx.getMessage());
                }
            }
            log.error("---> {}.persistAll() ---> Catch: {}", this.getClass().getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            // Luu InvHeader
            invHeaderCustomRepo.updateAmount(connection, context, invHeader);
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Cho subclass override neu can xu ly them sau khi batch xong.
     */
    protected void postPersist(RequestContext context, Connection connection, RefTransactionResponse refResponse) throws Exception {
        // Default: Khong lam gi
    }

    /**
     * Hook chạy trên đúng connection đang ghi transaction và trước commit. Handler
     * chuyên biệt có thể khóa/đối soát invariant liên chứng từ mà không làm thay
     * đổi luồng GI hiện hữu.
     */
    protected void validateBeforeCommit(
            RequestContext context,
            Connection connection,
            InvHeader invHeader,
            RefTransactionResponse refResponse,
            Set<Long> deleteIds
    ) throws Exception {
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
