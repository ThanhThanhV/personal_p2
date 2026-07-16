package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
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
import org.springframework.beans.factory.annotation.Autowired;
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

    @Autowired
    private ItemRepo itemRepo;

    @Autowired
    private WarehouseLocationRepo warehouseLocationRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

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
            Map<Long, List<InfoMessageDTO>> infoMessages) {
        if (ObjectUtils.isEmpty(records))
            return;

        // Pre-resolve IDs to Codes if present and populate idCollector
        resolveIdsToCodesBeforeLoad(records, idCollector);

        // Query any missing items or sites that weren't loaded by the base class due to blank codes
        Set<String> missingItemCodes = records.stream()
                .map(InvTransactionDTO::getItemCode)
                .filter(ObjectUtils::isNotEmpty)
                .filter(code -> !refResponse.getItemDTOMap().containsKey(code))
                .collect(Collectors.toSet());
        if (!missingItemCodes.isEmpty()) {
            Map<String, ItemDTO> missingItems = itemClient.getMapByCodes(context, missingItemCodes);
            refResponse.getItemDTOMap().putAll(missingItems);
        }

        Set<String> missingSiteCodes = records.stream()
                .map(InvTransactionDTO::getSiteCode)
                .filter(ObjectUtils::isNotEmpty)
                .filter(code -> !refResponse.getSiteDTOMap().containsKey(code))
                .collect(Collectors.toSet());
        if (!missingSiteCodes.isEmpty()) {
            Map<String, SiteDTO> missingSites = siteClient.getMapByCodes(context, missingSiteCodes);
            refResponse.getSiteDTOMap().putAll(missingSites);
        }

        Set<Long> invTransactionIds = ConcurrentHashMap.newKeySet();
        Set<String> siteCodes = idCollector.getSiteCodes();
        Set<String> itemCodes = idCollector.getItemCodes();
        Set<String> lotCodes = ConcurrentHashMap.newKeySet();
        Set<String> locationCodes = records.stream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // Also collect target locations, sites, and warehouses from
        // lotTransactionTransferDTO
        Set<String> targetLocationCodes = ConcurrentHashMap.newKeySet();
        Set<String> targetSiteCodes = ConcurrentHashMap.newKeySet();
        Set<String> targetWarehouseCodes = ConcurrentHashMap.newKeySet();

        records.forEach(dto -> {
            if (ObjectUtils.isNotEmpty(dto.getLotTransactions())) {
                dto.getLotTransactions().forEach(lotTx -> {
                    LotTransactionTransferDTO transferDTO = lotTx.getLotTransactionTransferDTO();
                    if (ObjectUtils.isNotEmpty(transferDTO)) {
                        if (transferDTO.getLocationCode() != null) {
                            targetLocationCodes.add(transferDTO.getLocationCode());
                        }
                        if (transferDTO.getSiteCode() != null) {
                            targetSiteCodes.add(transferDTO.getSiteCode());
                        }
                        if (transferDTO.getWarehouseCode() != null) {
                            targetWarehouseCodes.add(transferDTO.getWarehouseCode());
                        }
                    }
                });
            }
            if (dto.getData() != null) {
                Object toLocVal = dto.getData().get("toLocationCode");
                if (toLocVal != null) {
                    targetLocationCodes.add(toLocVal.toString());
                }
            }
        });

        Set<String> allLocationCodes = new HashSet<>();
        allLocationCodes.addAll(locationCodes);
        allLocationCodes.addAll(targetLocationCodes);

        Map<String, WarehouseResponse> warehouseResponseByMap = ObjectUtils.isNotEmpty(allLocationCodes)
                ? warehouseLocationService
                        .findWarehouseByCodes(context, allLocationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity(), (a, b) -> a))
                : new HashMap<>();

        Set<String> warehouseCodes = ConcurrentHashMap.newKeySet();
        warehouseCodes.addAll(idCollector.getWarehouseCodes());
        warehouseCodes.addAll(targetWarehouseCodes);
        siteCodes.addAll(targetSiteCodes);

        // Assign IDs, collect lot IDs and load existing target transactions if any
        Set<String> refCodes = ConcurrentHashMap.newKeySet();
        records.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0)
                invTransactionIds.add(id);
            else
                dto.setId(newId);

            if (ObjectUtils.isNotEmpty(dto.getRefCode())) {
                refCodes.add(dto.getRefCode());
            }

            if (ObjectUtils.isNotEmpty(dto.getLotTransactions())) {
                dto.getLotTransactions().forEach(lotTx -> {
                    if (lotTx.getLotCode() != null) {
                        lotCodes.add(lotTx.getLotCode());
                    }
                });
            }

            if (ObjectUtils.isNotEmpty(dto.getWarehouseCode())) {
                warehouseCodes.add(dto.getWarehouseCode());
            }

            String sourceLocationCode = dto.getLocationCode();
            WarehouseResponse sourceWarehouseRes = warehouseResponseByMap.get(sourceLocationCode);
            if (ObjectUtils.isNotEmpty(sourceWarehouseRes)) {
                String warehouseCode = sourceWarehouseRes.getCode();
                dto.setWarehouseCode(warehouseCode);
                warehouseCodes.add(warehouseCode);
                siteCodes.add(sourceWarehouseRes.getSiteCode());
            }

            // Also check target details of lotTransactionTransferDTO
            if (ObjectUtils.isNotEmpty(dto.getLotTransactions())) {
                dto.getLotTransactions().forEach(lotTx -> {
                    LotTransactionTransferDTO transferDTO = lotTx.getLotTransactionTransferDTO();
                    if (ObjectUtils.isNotEmpty(transferDTO) && transferDTO.getLocationCode() != null) {
                        WarehouseResponse targetWarehouseRes = warehouseResponseByMap
                                .get(transferDTO.getLocationCode());
                        if (ObjectUtils.isNotEmpty(targetWarehouseRes)) {
                            transferDTO.setWarehouseCode(targetWarehouseRes.getCode());
                            transferDTO.setSiteCode(targetWarehouseRes.getSiteCode());
                            warehouseCodes.add(targetWarehouseRes.getCode());
                            siteCodes.add(targetWarehouseRes.getSiteCode());
                        }
                    }
                });
            }
        });

        // Load existing inv_transactions by refCodes to populate target
        // inv_transactions
        if (ObjectUtils.isNotEmpty(refCodes)) {
            List<InvTransaction> existingTxs = invTransactionRepo.findByCompanyIdAndRefCodeIn(context.getCompanyId(),
                    refCodes);
            for (InvTransaction tx : existingTxs) {
                if (!refResponse.getInvTransactionDTOMap().containsKey(tx.getId())) {
                    InvTransactionDTO txDTO = MapperUtils.copy(tx, new InvTransactionDTO());
                    txDTO.setNew(false);
                    refResponse.getInvTransactionDTOMap().put(txDTO.getId(), txDTO);
                }
            }
        }

        if (lotCodes.isEmpty())
            lotCodes.add("#");

        // Load LotMasterDTOs and map
        List<LotMasterDTO> lotMasterDTOs = new CopyOnWriteArrayList<>();
        Map<String, LotMasterDTO> lotMasterMap = lotMasterRepo.getLotMasterDTOsBy(
                context.getCompanyId(), lotCodes, itemCodes, siteCodes, warehouseCodes,
                ApplicationConstants.STATUS_ACTIVE)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getCode,
                        Function.identity(),
                        (a, b) -> a));
        refResponse.setLotMasterDTOs(lotMasterDTOs);
        refResponse.setLotMasterDTOMap(lotMasterMap);

        // Load ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);
        refResponse.setItemSiteDTOMap(new ConcurrentHashMap<>(itemSiteByMap));

        // Load Warehouse
        Map<String, WarehouseDTO> warehouseDTOMap = warehouseClient.getMapByCodes(context, warehouseCodes);
        refResponse.setWarehouseDTOMap(warehouseDTOMap);

        // Load WarehouseLocation
        Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.getByCodes(context,
                allLocationCodes);
        refResponse.setWarehouseLocationDTOMap(warehouseLocationDTOMap);
    }

    private void resolveIdsToCodesBeforeLoad(List<InvTransactionDTO> records, IdCollector idCollector) {
        Set<Long> itemIdsToResolve = new HashSet<>();
        Set<Long> locationIdsToResolve = new HashSet<>();
        Set<Long> lotIdsToResolve = new HashSet<>();

        records.forEach(transaction -> {
            if (ObjectUtils.isEmpty(transaction.getItemCode()) && transaction.getItemId() != null) {
                itemIdsToResolve.add(transaction.getItemId());
            }
            if (ObjectUtils.isEmpty(transaction.getLocationCode()) && transaction.getLocationId() != null) {
                locationIdsToResolve.add(transaction.getLocationId());
            }
            if (ObjectUtils.isEmpty(transaction.getLotCode()) && transaction.getLotId() != null) {
                lotIdsToResolve.add(transaction.getLotId());
            }

            if (transaction.getData() != null) {
                Object toLocCodeVal = transaction.getData().get("toLocationCode");
                Object toLocIdVal = transaction.getData().get("toLocationId");
                if (ObjectUtils.isEmpty(toLocCodeVal) && toLocIdVal != null) {
                    try {
                        locationIdsToResolve.add(Long.parseLong(toLocIdVal.toString()));
                    } catch (Exception ignored) {}
                }

                Object transferObj = transaction.getData().get("lotTransactionTransferDTO");
                if (transferObj instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) transferObj;
                    Object tgtLocCode = map.get("locationCode");
                    Object tgtLocId = map.get("locationId");
                    if (ObjectUtils.isEmpty(tgtLocCode) && tgtLocId != null) {
                        try {
                            locationIdsToResolve.add(Long.parseLong(tgtLocId.toString()));
                        } catch (Exception ignored) {}
                    }
                }
            }

            if (transaction.getLotTransactions() != null) {
                transaction.getLotTransactions().forEach(lotTx -> {
                    if (ObjectUtils.isEmpty(lotTx.getLotCode()) && lotTx.getLotId() != null) {
                        lotIdsToResolve.add(lotTx.getLotId());
                    }
                    if (lotTx.getLotTransactionTransferDTO() != null) {
                        if (lotTx.getLotTransactionTransferDTO().getLocationId() != null
                                && ObjectUtils.isEmpty(lotTx.getLotTransactionTransferDTO().getLocationCode())) {
                            locationIdsToResolve.add(lotTx.getLotTransactionTransferDTO().getLocationId());
                        }
                    }
                });
            }
        });

        Map<Long, String> itemIdToCodeMap = new HashMap<>();
        if (!itemIdsToResolve.isEmpty()) {
            itemRepo.findAllById(itemIdsToResolve).forEach(item -> {
                itemIdToCodeMap.put(item.getId(), item.getCode());
            });
        }

        Map<Long, String> locationIdToCodeMap = new HashMap<>();
        if (!locationIdsToResolve.isEmpty()) {
            warehouseLocationRepo.findAllById(locationIdsToResolve).forEach(loc -> {
                locationIdToCodeMap.put(loc.getId(), loc.getCode());
            });
        }

        Map<Long, String> lotIdToCodeMap = new HashMap<>();
        if (!lotIdsToResolve.isEmpty()) {
            lotMasterRepo.findAllById(lotIdsToResolve).forEach(lot -> {
                lotIdToCodeMap.put(lot.getId(), lot.getCode());
            });
        }

        // Populate Codes back to DTOs and add to idCollector
        records.forEach(transaction -> {
            if (ObjectUtils.isEmpty(transaction.getItemCode()) && transaction.getItemId() != null) {
                String code = itemIdToCodeMap.get(transaction.getItemId());
                if (code != null) {
                    transaction.setItemCode(code);
                    idCollector.addItemCode(code);
                }
            }
            if (ObjectUtils.isEmpty(transaction.getLocationCode()) && transaction.getLocationId() != null) {
                String code = locationIdToCodeMap.get(transaction.getLocationId());
                if (code != null) {
                    transaction.setLocationCode(code);
                    idCollector.addLocationCode(code);
                }
            }
            if (ObjectUtils.isEmpty(transaction.getLotCode()) && transaction.getLotId() != null) {
                String code = lotIdToCodeMap.get(transaction.getLotId());
                if (code != null) {
                    transaction.setLotCode(code);
                    idCollector.addLotCode(code);
                }
            }

            if (transaction.getData() != null) {
                Object toLocCodeVal = transaction.getData().get("toLocationCode");
                Object toLocIdVal = transaction.getData().get("toLocationId");
                if (ObjectUtils.isEmpty(toLocCodeVal) && toLocIdVal != null) {
                    try {
                        Long targetLocId = Long.parseLong(toLocIdVal.toString());
                        String code = locationIdToCodeMap.get(targetLocId);
                        if (code != null) {
                            transaction.getData().put("toLocationCode", code);
                        }
                    } catch (Exception ignored) {}
                }

                Object transferObj = transaction.getData().get("lotTransactionTransferDTO");
                if (transferObj instanceof Map) {
                    Map<String, Object> map = (Map<String, Object>) transferObj;
                    Object tgtLocCode = map.get("locationCode");
                    Object tgtLocId = map.get("locationId");
                    if (ObjectUtils.isEmpty(tgtLocCode) && tgtLocId != null) {
                        try {
                            Long targetLocId = Long.parseLong(tgtLocId.toString());
                            String code = locationIdToCodeMap.get(targetLocId);
                            if (code != null) {
                                map.put("locationCode", code);
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }

            if (transaction.getLotTransactions() != null) {
                transaction.getLotTransactions().forEach(lotTx -> {
                    if (ObjectUtils.isEmpty(lotTx.getLotCode()) && lotTx.getLotId() != null) {
                        String code = lotIdToCodeMap.get(lotTx.getLotId());
                        if (code != null) {
                            lotTx.setLotCode(code);
                            idCollector.addLotCode(code);
                        }
                    }
                    if (lotTx.getLotTransactionTransferDTO() != null
                            && ObjectUtils.isEmpty(lotTx.getLotTransactionTransferDTO().getLocationCode())
                            && lotTx.getLotTransactionTransferDTO().getLocationId() != null) {
                        String code = locationIdToCodeMap.get(lotTx.getLotTransactionTransferDTO().getLocationId());
                        if (code != null) {
                            lotTx.getLotTransactionTransferDTO().setLocationCode(code);
                        }
                    }
                });
            }
        });
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader invHeader, RefTransactionResponse refResponse,
            Set<Long> deleteIds) {
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>(refResponse.getInvTransactionDTOMap().values());
        List<LotTransactionDTO> lotTransactionDTOs = new ArrayList<>(refResponse.getLotTransactionDTOMap().values());

        // Find and include target inv_transaction IDs in deleteIds if they correspond
        // to deleted refCodes
        Set<String> deletedRefCodes = deleteIds.stream()
                .map(id -> refResponse.getInvTransactionDTOMap().get(id))
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getRefCode)
                .filter(ObjectUtils::isNotEmpty)
                .collect(Collectors.toSet());

        if (ObjectUtils.isNotEmpty(deletedRefCodes)) {
            List<InvTransaction> targetTxs = invTransactionRepo.findByCompanyIdAndRefCodeIn(context.getCompanyId(),
                    deletedRefCodes);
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
                lotTransactionCustomRepo.deleteByTransactionIds(connection, context,
                        refResponse.getDeleteTransactionIds());
                invAccountingCustomRepo.deleteByTransactionIds(connection, context,
                        refResponse.getDeleteTransactionIds());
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
