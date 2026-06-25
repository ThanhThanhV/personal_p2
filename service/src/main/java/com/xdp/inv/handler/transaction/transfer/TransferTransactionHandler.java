package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.lib.utils.MapperUtils;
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
public class TransferTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    protected TransferTransactionBusiness getBusiness() {
        return StaticContextAccessor.getBean(TransferTransactionBusiness.class);
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return getBusiness();
    }

    @Override
    public List<String> getTypes() {
        return List.of("TRN-*", "TRN", "TRANSFER");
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

        Set<Long> siteIds = idCollector.getSiteIds();
        Set<Long> itemIds = idCollector.getItemIds();
        Set<Long> invTransactionIds = ConcurrentHashMap.newKeySet();
        Set<Long> lotIds = ConcurrentHashMap.newKeySet();
        Set<Long> locationIds = records.parallelStream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // Also collect target locations, sites, and warehouses from lotTransactionTransferDTO
        Set<Long> targetLocationIds = ConcurrentHashMap.newKeySet();
        Set<Long> targetSiteIds = ConcurrentHashMap.newKeySet();
        Set<Long> targetWarehouseIds = ConcurrentHashMap.newKeySet();

        records.forEach(dto -> {
            if (ObjectUtils.isNotEmpty(dto.getLotTransactions())) {
                dto.getLotTransactions().forEach(lotTx -> {
                    LotTransactionTransferDTO transferDTO = lotTx.getLotTransactionTransferDTO();
                    if (ObjectUtils.isNotEmpty(transferDTO)) {
                        if (transferDTO.getLocationId() != null) {
                            targetLocationIds.add(transferDTO.getLocationId());
                        }
                        if (transferDTO.getSiteId() != null) {
                            targetSiteIds.add(transferDTO.getSiteId());
                        }
                        if (transferDTO.getWarehouseId() != null) {
                            targetWarehouseIds.add(transferDTO.getWarehouseId());
                        }
                    }
                });
            }
        });

        Set<Long> allLocationIds = new HashSet<>();
        allLocationIds.addAll(locationIds);
        allLocationIds.addAll(targetLocationIds);

        Map<Long, WarehouseResponse> warehouseResponseByMap = ObjectUtils.isNotEmpty(allLocationIds)
                ? warehouseService
                .findWarehouseByIds(context, allLocationIds)
                .collect(Collectors.toMap(WarehouseResponse::getLocationId, Function.identity()))
                : new HashMap<>();

        Set<Long> warehouseIds = ConcurrentHashMap.newKeySet();
        warehouseIds.addAll(idCollector.getWarehouseIds());
        warehouseIds.addAll(targetWarehouseIds);
        siteIds.addAll(targetSiteIds);

        // Assign IDs, collect lot IDs and load existing target transactions if any
        Set<String> refCodes = ConcurrentHashMap.newKeySet();
        records.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0) invTransactionIds.add(id);
            else dto.setId(newId);

            if (ObjectUtils.isNotEmpty(dto.getRefCode())) {
                refCodes.add(dto.getRefCode());
            }

            if (ObjectUtils.isNotEmpty(dto.getLotTransactions())) {
                dto.getLotTransactions().forEach(lotTx -> {
                    if (lotTx.getLotId() != null) {
                        lotIds.add(lotTx.getLotId());
                    }
                });
            }

            if (ObjectUtils.isNotEmpty(dto.getWarehouseId())) {
                warehouseIds.add(dto.getWarehouseId());
            }

            Long sourceLocationId = dto.getLocationId();
            WarehouseResponse sourceWarehouseRes = warehouseResponseByMap.get(sourceLocationId);
            if (ObjectUtils.isNotEmpty(sourceWarehouseRes)) {
                Long warehouseId = sourceWarehouseRes.getId();
                dto.setWarehouseId(warehouseId);
                warehouseIds.add(warehouseId);
                siteIds.add(sourceWarehouseRes.getSiteId());
            }

            // Also check target details of lotTransactionTransferDTO
            if (ObjectUtils.isNotEmpty(dto.getLotTransactions())) {
                dto.getLotTransactions().forEach(lotTx -> {
                    LotTransactionTransferDTO transferDTO = lotTx.getLotTransactionTransferDTO();
                    if (ObjectUtils.isNotEmpty(transferDTO) && transferDTO.getLocationId() != null) {
                        WarehouseResponse targetWarehouseRes = warehouseResponseByMap.get(transferDTO.getLocationId());
                        if (ObjectUtils.isNotEmpty(targetWarehouseRes)) {
                            transferDTO.setWarehouseId(targetWarehouseRes.getId());
                            transferDTO.setSiteId(targetWarehouseRes.getSiteId());
                            transferDTO.setSiteCode(targetWarehouseRes.getSiteCode());
                            warehouseIds.add(targetWarehouseRes.getId());
                            siteIds.add(targetWarehouseRes.getSiteId());
                        }
                    }
                });
            }
        });

        // Load existing inv_transactions by refCodes to populate target inv_transactions
        if (ObjectUtils.isNotEmpty(refCodes)) {
            List<InvTransaction> existingTxs = invTransactionRepo.findByCompanyIdAndRefCodeIn(context.getCompanyId(), refCodes);
            for (InvTransaction tx : existingTxs) {
                if (!refResponse.getInvTransactionDTOMap().containsKey(tx.getId())) {
                    InvTransactionDTO txDTO = MapperUtils.copy(tx, new InvTransactionDTO());
                    txDTO.setNew(false);
                    refResponse.getInvTransactionDTOMap().put(txDTO.getId(), txDTO);
                }
            }
        }

        if (lotIds.isEmpty()) lotIds.add(-1L);

        // Load LotMasterDTOs and map
        List<LotMasterDTO> lotMasterDTOs = new CopyOnWriteArrayList<>();
        Map<Long, LotMasterDTO> lotMasterMap = lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, 1)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getId,
                        Function.identity(),
                        (a, b) -> a
                ));
        refResponse.setLotMasterDTOs(lotMasterDTOs);
        refResponse.setLotMasterDTOMap(lotMasterMap);

        // Load ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);
        refResponse.setItemSiteDTOMap(new ConcurrentHashMap<>(itemSiteByMap));

        // Load Warehouse
        Map<Long, WarehouseDTO> warehouseDTOMap = warehouseService.getMapDTOByIds(context, warehouseIds);
        refResponse.setWarehouseDTOMap(warehouseDTOMap);

        // Load WarehouseLocation
        Map<Long, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.getMapByIds(context, allLocationIds);
        refResponse.setWarehouseLocationDTOMap(warehouseLocationDTOMap);
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse, Set<Long> deleteIds) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(refResponse.getInvTransactionDTOMap().values());
        List<LotTransactionDTO> lotTransactionDTOs = new ArrayList<>(refResponse.getLotTransactionDTOMap().values());

        // Find and include target inv_transaction IDs in deleteIds if they correspond to deleted refCodes
        Set<String> deletedRefCodes = deleteIds.stream()
                .map(id -> refResponse.getInvTransactionDTOMap().get(id))
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getRefCode)
                .filter(ObjectUtils::isNotEmpty)
                .collect(Collectors.toSet());

        if (ObjectUtils.isNotEmpty(deletedRefCodes)) {
            List<InvTransaction> targetTxs = invTransactionRepo.findByCompanyIdAndRefCodeIn(context.getCompanyId(), deletedRefCodes);
            targetTxs.stream()
                    .map(InvTransaction::getId)
                    .forEach(deleteIds::add);
        }

        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            if (ObjectUtils.isNotEmpty(deleteIds)) {
                invTransactionCustomRepo.deleteByIds(connection, context, deleteIds);
            }

            refResponse.getDeleteTransactionIds().addAll(deleteIds);
            if (ObjectUtils.isNotEmpty(refResponse.getDeleteTransactionIds())) {
                lotTransactionCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
                invAccountingCustomRepo.deleteByTransactionIds(connection, context, refResponse.getDeleteTransactionIds());
            }

            if (ObjectUtils.isNotEmpty(invTransactionDTOs)) {
                invTransactionCustomRepo.processSaveAll(connection, context, invTransactionDTOs);
            }

            if (ObjectUtils.isNotEmpty(lotTransactionDTOs)) {
                lotTransactionCustomRepo.processSaveAll(connection, context, lotTransactionDTOs);
            }

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.persistAll() ---> Catch: {}", this.getClass().getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            invHeaderCustomRepo.updateAmount(connection, context, invHeader);
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
