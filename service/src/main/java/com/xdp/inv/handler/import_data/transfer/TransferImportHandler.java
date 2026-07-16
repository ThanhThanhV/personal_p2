package com.xdp.inv.handler.import_data.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class TransferImportHandler extends AbstractImportHandler {

    @Autowired
    private PackagingResolverService packagingResolverService;

    @Autowired
    private ItemRepo itemRepo;

    @Autowired
    private WarehouseLocationRepo warehouseLocationRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.TRN;
    }

    @Override
    public RefTransactionResponse initData(RequestContext context, List<InvHeaderDTO> headers) {
        resolveIdsToCodesBeforeLoad(headers);
        return super.initData(context, headers);
    }

    private void resolveIdsToCodesBeforeLoad(List<InvHeaderDTO> headers) {
        Set<Long> itemIdsToResolve = new HashSet<>();
        Set<Long> locationIdsToResolve = new HashSet<>();
        Set<Long> lotIdsToResolve = new HashSet<>();

        headers.forEach(dto -> {
            if (dto.getTransactions() != null) {
                dto.getTransactions().forEach(transaction -> {
                    // Source Item
                    if (ObjectUtils.isEmpty(transaction.getItemCode()) && transaction.getItemId() != null) {
                        itemIdsToResolve.add(transaction.getItemId());
                    }
                    // Source Location
                    if (ObjectUtils.isEmpty(transaction.getLocationCode()) && transaction.getLocationId() != null) {
                        locationIdsToResolve.add(transaction.getLocationId());
                    }
                    // Source Lot (flat)
                    if (ObjectUtils.isEmpty(transaction.getLotCode()) && transaction.getLotId() != null) {
                        lotIdsToResolve.add(transaction.getLotId());
                    }

                    // Target location from data (flat)
                    if (transaction.getData() != null) {
                        Object toLocCodeVal = transaction.getData().get("toLocationCode");
                        Object toLocIdVal = transaction.getData().get("toLocationId");
                        if (ObjectUtils.isEmpty(toLocCodeVal) && toLocIdVal != null) {
                            try {
                                locationIdsToResolve.add(Long.parseLong(toLocIdVal.toString()));
                            } catch (Exception ignored) {}
                        }

                        // Target location from nested lotTransactionTransferDTO in data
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

                    // Source and Target from nested lotTransactions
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

        // Populate Codes back to DTOs
        headers.forEach(dto -> {
            if (dto.getTransactions() != null) {
                dto.getTransactions().forEach(transaction -> {
                    if (ObjectUtils.isEmpty(transaction.getItemCode()) && transaction.getItemId() != null) {
                        String code = itemIdToCodeMap.get(transaction.getItemId());
                        if (code != null) transaction.setItemCode(code);
                    }
                    if (ObjectUtils.isEmpty(transaction.getLocationCode()) && transaction.getLocationId() != null) {
                        String code = locationIdToCodeMap.get(transaction.getLocationId());
                        if (code != null) transaction.setLocationCode(code);
                    }
                    if (ObjectUtils.isEmpty(transaction.getLotCode()) && transaction.getLotId() != null) {
                        String code = lotIdToCodeMap.get(transaction.getLotId());
                        if (code != null) transaction.setLotCode(code);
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

                        // Populate for nested lotTransactionTransferDTO in data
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
                                if (code != null) lotTx.setLotCode(code);
                            }
                            if (lotTx.getLotTransactionTransferDTO() != null
                                    && ObjectUtils.isEmpty(lotTx.getLotTransactionTransferDTO().getLocationCode())
                                    && lotTx.getLotTransactionTransferDTO().getLocationId() != null) {
                                String code = locationIdToCodeMap.get(lotTx.getLotTransactionTransferDTO().getLocationId());
                                if (code != null) lotTx.getLotTransactionTransferDTO().setLocationCode(code);
                            }
                        });
                    }
                });
            }
        });
    }

    @Override
    protected void processBusinessTransaction(
            RequestContext context,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        Long checkId = transaction.getCheckId();

        // 1. Validate quantity
        BigDecimal quantity = Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO);
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            errors.addTransaction(
                    checkId,
                    "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity
            );
            return;
        }

        // 2. Resolve Item
        ItemDTO itemDTO = null;
        if (ObjectUtils.isNotEmpty(transaction.getItemCode())) {
            itemDTO = response.getItemDTOMap().get(transaction.getItemCode());
        }
        if (itemDTO == null && transaction.getItemId() != null) {
            itemDTO = response.getItemDTOMap().values().stream()
                    .filter(item -> Objects.equals(item.getId(), transaction.getItemId()))
                    .findFirst()
                    .orElse(null);
        }
        if (itemDTO == null) {
            errors.addTransaction(
                    checkId,
                    "itemCode",
                    ApplicationConstants.ValidationCode.item_validate_not_found
            );
            return;
        }

        // 3. Resolve source location
        String sourceLocationCode = transaction.getLocationCode();
        WarehouseLocationDTO sourceLocation = null;
        if (ObjectUtils.isNotEmpty(sourceLocationCode)) {
            sourceLocation = response.getWarehouseLocationDTOMap().get(sourceLocationCode);
        }
        if (sourceLocation == null && transaction.getLocationId() != null) {
            sourceLocation = response.getWarehouseLocationDTOByIdMap().get(transaction.getLocationId());
        }
        if (sourceLocation == null) {
            errors.addTransaction(
                    checkId,
                    "locationCode",
                    ApplicationConstants.ValidationCode.data_not_found
            );
            return;
        }

        // 4. Resolve target location
        String targetLocationCode = null;
        Long targetLocationId = null;

        // Collect from lotTransactions list first
        if (transaction.getLotTransactions() != null) {
            for (LotTransactionDTO lotTx : transaction.getLotTransactions()) {
                if (lotTx.getLotTransactionTransferDTO() != null) {
                    if (lotTx.getLotTransactionTransferDTO().getLocationCode() != null) {
                        targetLocationCode = lotTx.getLotTransactionTransferDTO().getLocationCode();
                    }
                    if (lotTx.getLotTransactionTransferDTO().getLocationId() != null) {
                        targetLocationId = lotTx.getLotTransactionTransferDTO().getLocationId();
                    }
                    if (targetLocationCode != null || targetLocationId != null) {
                        break;
                    }
                }
            }
        }

        // Fallback to data map (containing toLocationCode / toLocationId, or lotTransactionTransferDTO map)
        if (targetLocationCode == null && targetLocationId == null && transaction.getData() != null) {
            Object toLocVal = transaction.getData().get("toLocationCode");
            if (toLocVal != null) {
                targetLocationCode = toLocVal.toString();
            }
            Object toLocIdVal = transaction.getData().get("toLocationId");
            if (toLocIdVal != null) {
                try {
                    targetLocationId = Long.parseLong(toLocIdVal.toString());
                } catch (Exception ignored) {}
            }

            Object transferObj = transaction.getData().get("lotTransactionTransferDTO");
            if (transferObj instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) transferObj;
                Object tgtLocCode = map.get("locationCode");
                if (tgtLocCode != null) targetLocationCode = tgtLocCode.toString();
                Object tgtLocId = map.get("locationId");
                if (tgtLocId != null) {
                    try {
                        targetLocationId = Long.parseLong(tgtLocId.toString());
                    } catch (Exception ignored) {}
                }
            }
        }

        WarehouseLocationDTO targetLocation = null;
        if (ObjectUtils.isNotEmpty(targetLocationCode)) {
            targetLocation = response.getWarehouseLocationDTOMap().get(targetLocationCode);
        }
        if (targetLocation == null && targetLocationId != null) {
            targetLocation = response.getWarehouseLocationDTOByIdMap().get(targetLocationId);
        }
        if (targetLocation == null) {
            errors.addTransaction(
                    checkId,
                    "toLocationCode",
                    ApplicationConstants.ValidationCode.data_not_found
            );
            return;
        }

        // Validate: No transfer from warehouse to location or vice versa
        if (sourceLocation.getWarehouseCode() != null && targetLocation.getWarehouseCode() != null) {
            boolean isSourceWarehouse = Objects.equals(sourceLocation.getWarehouseCode(), sourceLocation.getCode());
            boolean isTargetWarehouse = Objects.equals(targetLocation.getWarehouseCode(), targetLocation.getCode());
            if (isSourceWarehouse != isTargetWarehouse) {
                errors.addTransaction(
                        checkId,
                        "locationCode",
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type
                );
                return;
            }
        }

        // Validate packaging specifications
        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService.resolve(context, header.getTransaction(), transaction);
        if (packagingError != null) {
            errors.addTransaction(
                    checkId,
                    "itemPackagingId",
                    packagingError
            );
            return;
        }

        // 5. Resolve transferCode (refCode)
        String transferCode = transaction.getRefCode();
        if (ObjectUtils.isEmpty(transferCode)) {
            transferCode = "TRANSFER_" + SnowflakeId.getInstance().nextId();
            transaction.setRefCode(transferCode);
        }

        // 6. Update source transaction (current transaction object)
        transaction.setSiteCode(sourceLocation.getSiteCode());
        SiteDTO sourceSite = response.getSiteDTOMap().get(sourceLocation.getSiteCode());
        if (sourceSite != null) {
            transaction.setSiteId(sourceSite.getId());
        }
        transaction.setWarehouseCode(sourceLocation.getWarehouseCode());
        WarehouseDTO sourceWarehouse = response.getWarehouseDTOMap().get(sourceLocation.getWarehouseCode());
        if (sourceWarehouse != null) {
            transaction.setWarehouseId(sourceWarehouse.getId());
        }
        transaction.setLocationCode(sourceLocation.getCode());
        transaction.setLocationId(sourceLocation.getId());
        transaction.setLocationType(sourceLocation.getType());
        transaction.setItemId(itemDTO.getId());

        // Convert base quantity for source
        BigDecimal baseQuantity = quantity;
        String baseUnit = transaction.getUnitBase();
        if (!Objects.equals(transaction.getUnit(), transaction.getUnitBase()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = itemExchangeService.convertQuantity(context, transaction.getItemCode(), transaction.getUnit(), baseUnit, quantity);
        }
        transaction.setUnitBase(baseUnit);
        transaction.setBaseQuantity(baseQuantity);

        // 7. Create target transaction
        InvTransactionDTO targetTransaction = MapperUtils.copy(transaction, new InvTransactionDTO());
        targetTransaction.setId(SnowflakeId.getInstance().nextId());
        targetTransaction.setCheckId(targetTransaction.getId());
        targetTransaction.setNew(true);
        targetTransaction.setRefCode(transferCode);
        targetTransaction.setSiteCode(targetLocation.getSiteCode());
        SiteDTO targetSite = response.getSiteDTOMap().get(targetLocation.getSiteCode());
        if (targetSite != null) {
            targetTransaction.setSiteId(targetSite.getId());
        }
        targetTransaction.setWarehouseCode(targetLocation.getWarehouseCode());
        WarehouseDTO targetWarehouse = response.getWarehouseDTOMap().get(targetLocation.getWarehouseCode());
        if (targetWarehouse != null) {
            targetTransaction.setWarehouseId(targetWarehouse.getId());
        }
        targetTransaction.setLocationCode(targetLocation.getCode());
        targetTransaction.setLocationId(targetLocation.getId());
        targetTransaction.setLocationType(targetLocation.getType());
        targetTransaction.setItemId(itemDTO.getId());

        // Add both to response
        response.getInvTransactionDTOMap().put(transaction.getId(), transaction);
        response.getInvTransactionDTOMap().put(targetTransaction.getId(), targetTransaction);

        // 8. Process Lot Transactions (Source and Target)
        List<LotTransactionDTO> lotTransactionsToProcess = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(transaction.getLotTransactions())) {
            lotTransactionsToProcess.addAll(transaction.getLotTransactions());
        } else if (ObjectUtils.isNotEmpty(transaction.getLotCode()) || transaction.getLotId() != null) {
            LotTransactionDTO flatLotTx = new LotTransactionDTO();
            flatLotTx.setLotCode(transaction.getLotCode());
            flatLotTx.setLotId(transaction.getLotId());
            flatLotTx.setQuantity(transaction.getQuantity());
            flatLotTx.setUnit(transaction.getUnit());
            flatLotTx.setUnitCost(transaction.getUnitCost());

            LotTransactionTransferDTO transferDTO = null;
            if (transaction.getData() != null) {
                Object transferObj = transaction.getData().get("lotTransactionTransferDTO");
                if (transferObj instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) transferObj;
                    transferDTO = LotTransactionTransferDTO.builder()
                            .locationCode((String) map.get("locationCode"))
                            .locationId(map.get("locationId") != null ? Long.parseLong(map.get("locationId").toString()) : null)
                            .siteCode((String) map.get("siteCode"))
                            .siteId(map.get("siteId") != null ? Long.parseLong(map.get("siteId").toString()) : null)
                            .warehouseCode((String) map.get("warehouseCode"))
                            .warehouseId(map.get("warehouseId") != null ? Long.parseLong(map.get("warehouseId").toString()) : null)
                            .unit((String) map.get("unit"))
                            .quantity(map.get("quantity") != null ? new BigDecimal(map.get("quantity").toString()) : null)
                            .build();
                }
            }
            if (transferDTO == null) {
                transferDTO = LotTransactionTransferDTO.builder()
                        .locationCode(targetLocation.getCode())
                        .locationId(targetLocation.getId())
                        .siteCode(targetLocation.getSiteCode())
                        .siteId(targetSite != null ? targetSite.getId() : null)
                        .warehouseCode(targetLocation.getWarehouseCode())
                        .warehouseId(targetWarehouse != null ? targetWarehouse.getId() : null)
                        .unit(transaction.getUnit())
                        .quantity(transaction.getQuantity())
                        .build();
            }
            flatLotTx.setLotTransactionTransferDTO(transferDTO);
            lotTransactionsToProcess.add(flatLotTx);
        }

        if (ObjectUtils.isNotEmpty(lotTransactionsToProcess)) {
            for (LotTransactionDTO lotTx : lotTransactionsToProcess) {
                LotMasterDTO lotMasterDTO = null;
                if (ObjectUtils.isNotEmpty(lotTx.getLotCode())) {
                    lotMasterDTO = response.getLotMasterDTOMap().get(lotTx.getLotCode());
                }
                if (lotMasterDTO == null && lotTx.getLotId() != null) {
                    lotMasterDTO = response.getLotMasterDTOs().stream()
                            .filter(lot -> Objects.equals(lot.getId(), lotTx.getLotId()))
                            .findFirst()
                            .orElse(null);
                }
                if (ObjectUtils.isEmpty(lotMasterDTO)) {
                    errors.addTransaction(
                            checkId,
                            "lotTransactions",
                            ApplicationConstants.ValidationCode.lot_master_validate_not_found
                    );
                    continue;
                }

                BigDecimal checkQty = lotTx.getQuantity();
                if (!Objects.equals(lotTx.getUnit(), lotMasterDTO.getUnit())) {
                    checkQty = itemExchangeService.convertQuantity(
                            context, transaction.getItemCode(), lotTx.getUnit(), lotMasterDTO.getUnit(), lotTx.getQuantity()
                    );
                }
                if (checkQty.compareTo(lotMasterDTO.getAvailable()) > 0) {
                    errors.addTransaction(
                            checkId,
                            "lotTransactions",
                            ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability
                    );
                    continue;
                }

                // Source Lot Transaction
                LotTransactionDTO srcLotTx = LotTransactionDTO.create(
                        context, header.getId(), header.getTransCode(), header.getTransaction(),
                        transaction, lotMasterDTO, lotTx.getQuantity()
                );
                srcLotTx.setId(SnowflakeId.getInstance().nextId());
                srcLotTx.setNew(true);
                srcLotTx.setRefCode(transferCode);
                srcLotTx.setRefType(ApplicationConstants.TransferType.SOURCE.getValue());
                srcLotTx.setInvTransactionId(transaction.getId());
                srcLotTx.setSiteCode(transaction.getSiteCode());
                srcLotTx.setSiteId(transaction.getSiteId());
                srcLotTx.setWarehouseCode(transaction.getWarehouseCode());
                srcLotTx.setWarehouseId(transaction.getWarehouseId());
                srcLotTx.setLocationCode(transaction.getLocationCode());
                srcLotTx.setLocationId(transaction.getLocationId());
                srcLotTx.setLocationType(transaction.getLocationType());

                // Target Lot Transaction
                LotTransactionDTO targetLotTx = MapperUtils.copy(srcLotTx, new LotTransactionDTO());
                targetLotTx.setId(SnowflakeId.getInstance().nextId());
                targetLotTx.setNew(true);
                targetLotTx.setRefType(ApplicationConstants.TransferType.TARGET.getValue());
                targetLotTx.setInvTransactionId(targetTransaction.getId());
                targetLotTx.setSiteCode(targetTransaction.getSiteCode());
                targetLotTx.setSiteId(targetTransaction.getSiteId());
                targetLotTx.setWarehouseCode(targetTransaction.getWarehouseCode());
                targetLotTx.setWarehouseId(targetTransaction.getWarehouseId());
                targetLotTx.setLocationCode(targetLocation.getCode());
                targetLotTx.setLocationId(targetLocation.getId());
                targetLotTx.setLocationType(targetLocation.getType());
                targetLotTx.setSiteId(targetTransaction.getSiteId());
                targetLotTx.setWarehouseId(targetTransaction.getWarehouseId());

                // Set lotTransactionTransferDTO for source
                LotTransactionTransferDTO lotTransferDTO = LotTransactionTransferDTO.builder()
                        .id(targetLotTx.getId())
                        .refCode(transferCode)
                        .refType(ApplicationConstants.TransferType.TARGET.getValue())
                        .siteCode(targetTransaction.getSiteCode())
                        .siteId(targetTransaction.getSiteId())
                        .warehouseCode(targetTransaction.getWarehouseCode())
                        .warehouseId(targetTransaction.getWarehouseId())
                        .locationCode(targetTransaction.getLocationCode())
                        .locationId(targetTransaction.getLocationId())
                        .locationType(targetTransaction.getLocationType())
                        .unit(lotTx.getUnit())
                        .quantity(lotTx.getQuantity())
                        .unitCost(lotTx.getUnitCost())
                        .build();
                srcLotTx.setLotTransactionTransferDTO(lotTransferDTO);

                response.getLotTransactionDTOMap().put(srcLotTx.getId(), srcLotTx);
                response.getLotTransactionDTOMap().put(targetLotTx.getId(), targetLotTx);
            }
        }
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            List<InvHeaderDTO> headers,
            IdCollector idCollector,
            RefTransactionResponse response
    ) {
        Set<String> siteCodes = idCollector.getSiteCodes();
        Set<String> itemCodes = idCollector.getItemCodes();
        Set<String> lotCodes = new HashSet<>();

        Set<String> locationCodes = headers.stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .map(InvTransactionDTO::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<String> targetLocationCodes = new HashSet<>();
        headers.stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .forEach(dto -> {
                    if (dto.getLotTransactions() != null) {
                        dto.getLotTransactions().forEach(lotTx -> {
                            if (lotTx.getLotTransactionTransferDTO() != null
                                    && lotTx.getLotTransactionTransferDTO().getLocationCode() != null) {
                                targetLocationCodes.add(lotTx.getLotTransactionTransferDTO().getLocationCode());
                            }
                        });
                    }
                    if (dto.getData() != null) {
                        Object toLocVal = dto.getData().get("toLocationCode");
                        if (toLocVal != null) {
                            targetLocationCodes.add(toLocVal.toString());
                        }

                        Object transferObj = dto.getData().get("lotTransactionTransferDTO");
                        if (transferObj instanceof Map) {
                            Map<?, ?> map = (Map<?, ?>) transferObj;
                            Object tgtLocCode = map.get("locationCode");
                            if (tgtLocCode != null) {
                                targetLocationCodes.add(tgtLocCode.toString());
                            }
                        }
                    }
                });

        Set<String> allLocationCodes = new HashSet<>();
        allLocationCodes.addAll(locationCodes);
        allLocationCodes.addAll(targetLocationCodes);

        Map<String, WarehouseResponse> warehouseResponseByMap = ObjectUtils.isNotEmpty(allLocationCodes)
                ? new ConcurrentHashMap<>(
                warehouseLocationService.findWarehouseByCodes(context, allLocationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getLocationCode, Function.identity(), (a, b) -> a)))
                : new HashMap<>();

        Set<String> warehouseCodes = ConcurrentHashMap.newKeySet();

        // Map and validate locations
        headers.forEach(dto -> {
            dto.getTransactions().forEach(transaction -> {
                if (ObjectUtils.isNotEmpty(transaction.getLotTransactions())) {
                    transaction.getLotTransactions().forEach(lotTx -> {
                        if (ObjectUtils.isNotEmpty(lotTx.getLotCode())) {
                            lotCodes.add(lotTx.getLotCode());
                        }
                    });
                }
                if (ObjectUtils.isNotEmpty(transaction.getLotCode())) {
                    lotCodes.add(transaction.getLotCode());
                }

                String locationCode = transaction.getLocationCode();
                WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationCode);
                if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                    String warehouseCode = warehouseResponse.getCode();
                    transaction.setWarehouseCode(warehouseCode);
                    warehouseCodes.add(warehouseCode);
                    siteCodes.add(warehouseResponse.getSiteCode());
                }

                // Check target details
                String targetLocationCode = null;
                if (transaction.getLotTransactions() != null) {
                    for (LotTransactionDTO lotTx : transaction.getLotTransactions()) {
                        if (lotTx.getLotTransactionTransferDTO() != null
                                && lotTx.getLotTransactionTransferDTO().getLocationCode() != null) {
                            targetLocationCode = lotTx.getLotTransactionTransferDTO().getLocationCode();
                            break;
                        }
                    }
                }
                if (targetLocationCode == null && transaction.getData() != null) {
                    Object toLocVal = transaction.getData().get("toLocationCode");
                    if (toLocVal != null) {
                        targetLocationCode = toLocVal.toString();
                    }
                    Object transferObj = transaction.getData().get("lotTransactionTransferDTO");
                    if (transferObj instanceof Map) {
                        Map<?, ?> map = (Map<?, ?>) transferObj;
                        Object tgtLocCode = map.get("locationCode");
                        if (tgtLocCode != null) targetLocationCode = tgtLocCode.toString();
                    }
                }
                if (targetLocationCode != null) {
                    WarehouseResponse targetWarehouseResponse = warehouseResponseByMap.get(targetLocationCode);
                    if (ObjectUtils.isNotEmpty(targetWarehouseResponse)) {
                        warehouseCodes.add(targetWarehouseResponse.getCode());
                        siteCodes.add(targetWarehouseResponse.getSiteCode());
                    }
                }
            });
        });

        if (lotCodes.isEmpty()) lotCodes.add("#");

        // Load LotMasterDTOs and map
        List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();
        Map<String, LotMasterDTO> lotMasterMap = lotMasterRepo
                .getLotMasterDTOsBy(context.getCompanyId(), lotCodes, itemCodes, siteCodes, warehouseCodes, 1)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toConcurrentMap(
                        LotMasterDTO::getCode,
                        Function.identity(),
                        (a, b) -> a
                ));
        response.setLotMasterDTOs(lotMasterDTOs);
        response.setLotMasterDTOMap(lotMasterMap);

        // Lay du lieu ItemSite
        Map<String, ItemSiteDTO> itemSiteByMap = itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);
        response.setItemSiteDTOMap(new HashMap<>(itemSiteByMap));

        // Lay du lieu Warehouse neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseDTOMap())) {
            Map<String, WarehouseDTO> warehouseDTOMap = warehouseService.getByCodes(context, warehouseCodes).stream()
                    .collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity(), (a, b) -> a));
            response.setWarehouseDTOMap(new HashMap<>(warehouseDTOMap));
        }

        // Load WarehouseLocation neu chua co
        if (ObjectUtils.isEmpty(response.getWarehouseLocationDTOMap())) {
            Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = warehouseLocationService.getByCodes(context, allLocationCodes);
            response.setWarehouseLocationDTOMap(new HashMap<>(warehouseLocationDTOMap));
        }
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse response) {
        log.info("-----> TransferImportHandler.saveBatchOtherAll() ---> Init...");

        // Save Lot Transaction data
        List<LotTransactionDTO> lotTransactionDTOs = response.getLotTransactionDTOMap().values().stream().toList();
        lotTransactionCustomRepo.processSaveAll(connection, context, lotTransactionDTOs);
    }
}
