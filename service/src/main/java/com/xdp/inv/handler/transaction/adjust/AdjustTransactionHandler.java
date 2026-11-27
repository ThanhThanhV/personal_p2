package com.xdp.inv.handler.transaction.adjust;

import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@FieldDefaults(level = AccessLevel.PROTECTED)
public class AdjustTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    // Dung chung cho DIRECT, INVOICE va AUDIT de thong nhat preload va JDBC batch.
    // AUDIT duoc AdjustAuditTransactionBusiness kiem tra tham chieu/han muc truoc;
    // AdjustTransactionBusiness tao bien dong dung lo nguon qua nhanh linkedAudit.
    protected AdjustTransactionBusiness getBusiness() {
        return StaticContextAccessor.getBean(AdjustTransactionBusiness.class);
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return getBusiness();
    }

    @Override
    public List<String> getTypes() {
        return List.of("ADJ-*");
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

        Set<String> siteCodes = idCollector.getSiteCodes();
        Set<String> itemCodes = idCollector.getItemCodes();
        Set<Long> invTransactionIds = ConcurrentHashMap.newKeySet();
        Set<String> lotCodes = ConcurrentHashMap.newKeySet();

        // Gan ID, collect lot codes
        records.stream().forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0) invTransactionIds.add(id);
            else dto.setId(newId);

            if (ObjectUtils.isNotEmpty(dto.getLotCode())) {
                lotCodes.add(dto.getLotCode());
            }
        });

        if (lotCodes.isEmpty()) lotCodes.add("#");

        // Load LotMasterDTOs và map
        List<LotMasterDTO> lotMasterDTOs = new CopyOnWriteArrayList<>();
        Map<String, LotMasterDTO> lotMasterMap = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotCodes, 1)).stream()
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getCode,
                        Function.identity(),
                        (a, b) -> a
                ));
        refResponse.setLotMasterDTOs(lotMasterDTOs);
        refResponse.setLotMasterDTOMap(lotMasterMap);

        // Load Warehouse Location and Warehouse details based on locationCodes
        Set<String> locationCodes = records.stream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = locationCodes.isEmpty()
                ? new HashMap<>()
                : mdCatalog.locationsByCodes(context, locationCodes);
        refResponse.setWarehouseLocationDTOMap(warehouseLocationDTOMap);

        Set<String> warehouseCodes = ConcurrentHashMap.newKeySet();
        warehouseCodes.addAll(locationCodes); // Fallback: locationCode could be warehouseCode

        records.forEach(dto -> {
            String locationCode = dto.getLocationCode();
            WarehouseLocationDTO locDTO = warehouseLocationDTOMap.get(locationCode);
            if (ObjectUtils.isNotEmpty(locDTO)) {
                String warehouseCode = locDTO.getWarehouseCode();
                if (warehouseCode != null) {
                    warehouseCodes.add(warehouseCode);
                }
            }
        });

        if (ObjectUtils.isNotEmpty(warehouseCodes)) {
            refResponse.getWarehouseDTOMap().putAll(mdCatalog.warehousesByCodes(context, warehouseCodes));
        }

        // Load ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);
        refResponse.setItemSiteDTOMap(new ConcurrentHashMap<>(itemSiteByMap));
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse, Set<Long> deleteIds) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(refResponse.getInvTransactionDTOMap().values());
        List<LotTransactionDTO> lotTransactionDTOs = new ArrayList<>(refResponse.getLotTransactionDTOMap().values());
        // List<ItemWarehouseDTO> itemWarehouseDTOs = new ArrayList<>(refResponse.getItemWarehouseDTOMap().values());

        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            // Chi luu trong transaction cua processSave/create/update de loi serial rollback ca phieu.
            if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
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
                log.info("---> AdjustTransactionHandler.persistAll() ---> InvTransactionDTO Size: {}", invTransactionDTOs.size());
                invTransactionCustomRepo.processSaveAll(connection, context, invTransactionDTOs);
            }

            if (ObjectUtils.isNotEmpty(lotTransactionDTOs)) {
                log.info("---> AdjustTransactionHandler.persistAll() ---> LotTransactionDTO Size: {}", lotTransactionDTOs.size());
                lotTransactionCustomRepo.processSaveAll(connection, context, lotTransactionDTOs);
            }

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

            // Tinh tong tien cung transaction; khong ghi them khi buoc luu chi tiet da loi.
            invHeaderCustomRepo.calculateAmount(connection, context, invHeader);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", this.getClass().getSimpleName(), e.getMessage(), e);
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

}
