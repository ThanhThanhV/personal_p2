package com.xdp.inv.handler.import_data.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.xdp.inv.utils.MapUtils.add;
import static com.xdp.inv.utils.MapUtils.resolve;

/**
 * Import điều chuyển V1 từ {@code InvHeaderDTO.lotTransactions}.
 *
 * @deprecated Dùng {@code TransferV2ImportHandler}; payload V2 nằm trong
 * {@code InvHeaderDTO.transactions} và type là {@code TRANSFER}.
 */
@Deprecated(since = "Transfer V2", forRemoval = true)
@Slf4j
@Component
public class TransferImportHandler extends AbstractImportHandler {

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.TRN;
    }

    @Override
    protected List<? extends BaseTransactionDTO> getImportRecords(InvHeaderDTO header) {
        return Optional.ofNullable(header.getLotTransactions()).orElseGet(List::of);
    }

    @Override
    protected void validateImportStructure(InvHeaderDTO header, ImportErrors errors) {
        if (ObjectUtils.isNotEmpty(header.getTransactions())) {
            errors.addHeader(
                    header.getCheckId(),
                    "transactions",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_equals_transaction
            );
        }
    }

    @Override
    protected void initImportRecord(
            RequestContext context, InvHeaderDTO header, BaseTransactionDTO record
    ) {
        LotTransactionDTO lot = (LotTransactionDTO) record;
        lot.setCheckId(Optional.ofNullable(lot.getCheckId()).orElse(lot.getId()));
        lot.setCompanyId(context.getCompanyId());
        lot.setInvHeaderId(header.getId());
        lot.setCreateBy(context.getRequester());
        lot.setUpdateBy(context.getRequester());
        lot.setCreateDate(context.getRequestTime());
        lot.setModifiedDate(context.getRequestTime());
        lot.setStatus(ApplicationConstants.STATUS_NEW);
        lot.setNew(true);
    }

    @Override
    protected void validateImportRecord(
            InvHeaderDTO header, BaseTransactionDTO record,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        LotTransactionDTO lot = (LotTransactionDTO) record;
        Long checkId = Optional.ofNullable(lot.getCheckId()).orElse(lot.getId());
        if (!validateAndNormalizeImportUnit(
                lot.getUnit(), lot::setUnit,
                checkId, "unit", errors
        )) {
            return;
        }
        if (ObjectUtils.isEmpty(lot.getItemCode()) && lot.getItemId() == null) {
            errors.addTransaction(checkId, "item",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_item_code);
        }
        if (ObjectUtils.isEmpty(lot.getLotCode()) && lot.getLotId() == null) {
            errors.addTransaction(checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }
        if (lot.getQuantity() == null || lot.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            errors.addTransaction(checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity);
        }
        LotTransactionTransferDTO transfer = lot.getLotTransactionTransferDTO();
        if (transfer == null) {
            errors.addTransaction(checkId, "lotTransactionTransferDTO",
                    ApplicationConstants.ValidationCode.data_not_found);
            return;
        }
        validateAndNormalizeImportUnit(
                transfer.getUnit(), transfer::setUnit,
                checkId, "toUnit", errors
        );
    }

    @Override
    protected void processImportRecord(
            RequestContext context, InvHeaderDTO header, BaseTransactionDTO record,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        List<LotTransactionDTO> rows = buildTransferRows(
                context, header, List.of((LotTransactionDTO) record), response, errors);
        rows.forEach(row -> response.getLotTransactionDTOMap().put(row.getId(), row));
    }

    @Override
    protected void storeImportRecord(
            RefTransactionResponse response,
            BaseTransactionDTO record
    ) {
        // SOURCE and TARGET are stored by processImportRecord.
    }

    @Override
    protected void savePrimaryRecords(
            Connection connection, RequestContext context,
            RefTransactionResponse response
    ) {
        List<LotTransactionDTO> rows = new ArrayList<>(
                response.getLotTransactionDTOMap().values());
        if (ObjectUtils.isNotEmpty(rows)) {
            lotTransactionCustomRepo.processSaveAll(connection, context, rows);
        }
    }

    @Override
    protected void saveBatchOtherAll(
            Connection connection, RequestContext context,
            RefTransactionResponse response
    ) {
        // Transfer import persists only header and lot_transaction rows.
    }

    @Override
    protected void saveBatchAll(
            RequestContext context, List<InvHeaderDTO> headers,
            RefTransactionResponse response
    ) {
        super.saveBatchAll(context, headers, response);
        response.getLotTransactionDTOMap().values().stream()
                .map(LotTransactionDTO::getInvHeaderId)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(headerId ->
                invHeaderRepo.updateTotalAmountByLotTrans(
                        context.getCompanyId(), headerId,
                        ApplicationConstants.TransferType.SOURCE.getValue(), Set.of(-1L)));
    }

    private List<LotTransactionDTO> buildTransferRows(
            RequestContext context,
            InvHeaderDTO header,
            List<LotTransactionDTO> sourceRows,
            RefTransactionResponse refs,
            ImportErrors errors
    ) {
        enrichReferences(context, sourceRows, refs);
        List<LotTransactionDTO> result = new ArrayList<>(sourceRows.size() * 2);

        for (LotTransactionDTO request : sourceRows) {
            Long checkId = Optional.ofNullable(request.getCheckId()).orElse(request.getId());
            ItemDTO item = resolve(request.getItemCode(), request.getItemId(),
                    refs.getItemDTOMap(), refs.getItemDTOByIdMap());
            LotMasterDTO lot = resolve(request.getLotCode(), request.getLotId(),
                    refs.getLotMasterDTOMap(), refs.getLotMasterDTOByIdMap());
            if (item == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found);
            }
            if (lot == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            }

            LotTransactionTransferDTO transfer = request.getLotTransactionTransferDTO();
            if (transfer == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
            }
            ItemDTO targetItem = ObjectUtils.isNotEmpty(transfer.getItemCode())
                    || transfer.getItemId() != null
                    ? resolve(transfer.getItemCode(), transfer.getItemId(),
                        refs.getItemDTOMap(), refs.getItemDTOByIdMap())
                    : item;
            if (targetItem == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found);
            }

            if (ObjectUtils.isEmpty(request.getLocationCode())
                    && request.getLocationId() == null) {
                request.setLocationCode(lot.getLocationCode());
                request.setLocationId(lot.getLocationId());
            }
            Map<Long, List<InfoMessageDTO>> storageErrors = new HashMap<>();
            InvTransactionDTO sourceStorage = storageOf(
                    request.getSiteCode(), request.getSiteId(),
                    request.getWarehouseCode(), request.getWarehouseId(),
                    request.getLocationCode(), request.getLocationId());
            ValidateUtils.resolveWarehouseOrLocation(
                    context, sourceStorage, refs, true, storageErrors,
                    checkId, "location", null);

            InvTransactionDTO targetStorage = storageOf(
                    transfer.getSiteCode(), transfer.getSiteId(),
                    transfer.getWarehouseCode(), transfer.getWarehouseId(),
                    transfer.getLocationCode(), transfer.getLocationId());
            ValidateUtils.resolveWarehouseOrLocation(
                    context, targetStorage, refs, true, storageErrors,
                    checkId, "toLocation", null);
            if (!storageErrors.isEmpty()) {
                errors.addTransactionErrors(storageErrors);
                continue;
            }
            applyStorage(request, sourceStorage);
            applyStorage(transfer, targetStorage);

            if (!matchesLotSource(request, item, lot)
                    || sameStorage(request, transfer)) {
                errors.addTransaction(
                        checkId,
                        sameStorage(request, transfer) ? "toLocation" : "location",
                        ApplicationConstants.ValidationCode.invalid_request
                );
                continue;
            }

            WarehouseLocationDTO sourceLocation = request.getLocationId() == null
                    ? null
                    : resolve(request.getLocationCode(), request.getLocationId(),
                    refs.getWarehouseLocationDTOMap(), refs.getWarehouseLocationDTOByIdMap());
            WarehouseLocationDTO targetLocation = transfer.getLocationId() == null
                    ? null
                    : resolve(transfer.getLocationCode(), transfer.getLocationId(),
                    refs.getWarehouseLocationDTOMap(), refs.getWarehouseLocationDTOByIdMap());

            String sourceWarehouseCode = ObjectUtils.isNotEmpty(request.getWarehouseCode())
                    ? request.getWarehouseCode() : request.getLocationCode();
            String targetWarehouseCode = ObjectUtils.isNotEmpty(transfer.getWarehouseCode())
                    ? transfer.getWarehouseCode() : transfer.getLocationCode();
            ResolvedPlace source = resolvePlace(sourceWarehouseCode, request.getWarehouseId(),
                    request.getSiteCode(), request.getSiteId(), sourceLocation, refs);
            ResolvedPlace target = resolvePlace(targetWarehouseCode, transfer.getWarehouseId(),
                    transfer.getSiteCode(), transfer.getSiteId(), targetLocation, refs);

            if (source.warehouse == null || source.site == null
                    || target.warehouse == null || target.site == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            }

            String transferCode = ObjectUtils.isNotEmpty(request.getRefCode())
                    ? request.getRefCode()
                    : "TRANSFER_" + SnowflakeId.getInstance().nextId();

            LotTransactionDTO sourceRow = canonicalRow(context, header, request, item, lot,
                    source, transferCode, ApplicationConstants.TransferType.SOURCE.getValue());
            sourceRow.setCheckId(checkId);

            LotTransactionDTO targetRow = canonicalRow(context, header, request, targetItem, lot,
                    target, transferCode, ApplicationConstants.TransferType.TARGET.getValue());
            targetRow.setId(Optional.ofNullable(transfer.getId())
                    .orElse(SnowflakeId.getInstance().nextId()));
            targetRow.setUnit(Optional.ofNullable(transfer.getUnit()).orElse(targetItem.getUnit()));
            targetRow.setUnitBase(targetItem.getUnit());

            boolean sameStorageAndItem = sameReference(item.getId(), targetItem.getId(), item.getCode(), targetItem.getCode())
                    && sameReference(source.site.getId(), target.site.getId(), source.site.getCode(), target.site.getCode())
                    && sameReference(source.warehouse.getId(), target.warehouse.getId(), source.warehouse.getCode(), target.warehouse.getCode())
                    && Objects.equals(source.location == null ? null : source.location.getId(), target.location == null ? null : target.location.getId());

            boolean isAutoFindTargetLot = header != null
                    && (Boolean.TRUE.equals(header.getAutoFindTargetLot())
                        || (header.getData() != null && Boolean.TRUE.equals(header.getData().get("autoFindTargetLot"))));
            boolean hasSpecifiedTargetLot = ObjectUtils.isNotEmpty(transfer.getLotCode())
                    || (transfer.getLotId() != null && transfer.getLotId() > 0);

            LotMasterDTO targetLot = null;
            if (sameStorageAndItem && (isAutoFindTargetLot || hasSpecifiedTargetLot)) {
                targetLot = lot;
            } else if (hasSpecifiedTargetLot || isAutoFindTargetLot) {
                String requestedTargetLotCode = ObjectUtils.isNotEmpty(transfer.getLotCode())
                        ? transfer.getLotCode()
                        : hasSpecifiedTargetLot ? null : lot.getCode();
                targetLot = lotService.findTransferTargetLot(
                        context, targetItem.getId(), target.site.getId(), target.warehouse.getId(),
                        target.location == null ? null : target.location.getId(),
                        requestedTargetLotCode, transfer.getLotId());
            }

            targetRow.setLotId(targetLot == null ? 0L : targetLot.getId());
            targetRow.setLotCode(targetLot != null ? targetLot.getCode()
                    : ObjectUtils.isNotEmpty(transfer.getLotCode()) ? transfer.getLotCode() : lot.getCode());

            sourceRow.setLotTransactionTransferDTO(LotTransactionTransferDTO.builder()
                    .id(targetRow.getId())
                    .refCode(transferCode)
                    .refType(ApplicationConstants.TransferType.TARGET.getValue())
                    .itemCode(targetItem.getCode()).itemId(targetItem.getId())
                    .lotCode(targetRow.getLotCode()).lotId(targetRow.getLotId())
                    .siteCode(target.site.getCode()).siteId(target.site.getId())
                    .warehouseCode(target.warehouse.getCode()).warehouseId(target.warehouse.getId())
                    .locationCode(target.location == null ? target.warehouse.getCode() : target.location.getCode())
                    .locationId(target.location == null ? null : target.location.getId())
                    .locationType(target.location == null
                            ? ApplicationConstants.WarehouseType.WAREHOUSE.getValue() : target.location.getType())
                    .unit(targetRow.getUnit()).quantity(targetRow.getQuantity()).unitCost(targetRow.getUnitCost())
                    .build());

            result.add(sourceRow);
            result.add(targetRow);
        }
        return result;
    }

    private LotTransactionDTO canonicalRow(
            RequestContext context, InvHeaderDTO header, LotTransactionDTO request,
            ItemDTO item, LotMasterDTO lot, ResolvedPlace place,
            String refCode, String refType
    ) {
        LotTransactionDTO row = MapperUtils.copy(request, new LotTransactionDTO());
        row.setId(SnowflakeId.getInstance().nextId());
        row.setInvHeaderId(header.getId());
        row.setInvTransactionId(null);
        row.setItemCode(item.getCode());
        row.setItemId(item.getId());
        row.setItemName(item.getName());
        row.setPricingMethod(item.getPricingMethod());
        row.setStandardCost(ApplicationConstants.PricingMethod.isStandardCost(item.getPricingMethod())
                ? lotService.getStandardCostSnapshot(context, lot.getId(), item.getStandardCost())
                : item.getStandardCost());
        row.setUnitBase(item.getUnit());
        row.setLotCode(lot.getCode());
        row.setLotId(lot.getId());
        row.setSiteCode(place.site.getCode());
        row.setSiteId(place.site.getId());
        row.setWarehouseCode(place.warehouse.getCode());
        row.setWarehouseId(place.warehouse.getId());
        row.setLocationCode(place.location == null ? place.warehouse.getCode() : place.location.getCode());
        row.setLocationId(place.location == null ? null : place.location.getId());
        row.setLocationType(place.location == null
                ? ApplicationConstants.WarehouseType.WAREHOUSE.getValue() : place.location.getType());
        row.setUnit(Optional.ofNullable(request.getUnit()).orElse(lot.getUnit()));
        BigDecimal actualLotCost = Optional.ofNullable(lot.getUnitCost()).orElse(request.getUnitCost());
        row.setUnitCostAtTime(actualLotCost);
        if (ApplicationConstants.PricingMethod.isManualSpecificCost(item.getPricingMethod())) {
            BigDecimal manualCost = Optional.ofNullable(request.getUnitCost())
                    .filter(cost -> cost.compareTo(BigDecimal.ZERO) != 0)
                    .orElse(actualLotCost);
            if (manualCost.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
            }
            row.setUnitCost(manualCost);
        } else {
            row.setUnitCost(actualLotCost);
        }
        row.setQuantity(Optional.ofNullable(request.getQuantity()).orElse(BigDecimal.ZERO));
        row.setRefCode(refCode);
        row.setRefType(refType);
        row.setTransCode(header.getTransCode());
        row.setAction(ApplicationConstants.LotAction.TRANSFER.name());
        row.setCompanyId(context.getCompanyId());
        row.setCreateBy(context.getRequester());
        row.setUpdateBy(context.getRequester());
        row.setCreateDate(context.getRequestTime());
        row.setModifiedDate(context.getRequestTime());
        row.setStatus(ApplicationConstants.STATUS_NEW);
        row.setNew(true);
        row.updateTotalAmount();
        return row;
    }

    private void enrichReferences(
            RequestContext context,
            List<LotTransactionDTO> rows,
            RefTransactionResponse response
    ) {
        Set<String> itemCodes = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();

        rows.forEach(row -> {
            add(row.getItemCode(), itemCodes);
            add(row.getItemId(), itemIds);
            add(row.getLotCode(), lotCodes);
            add(row.getLotId(), lotIds);
            add(row.getLocationCode(), locationCodes);
            add(row.getLocationId(), locationIds);
            add(row.getLocationCode(), warehouseCodes);
            add(row.getWarehouseCode(), warehouseCodes);
            add(row.getWarehouseId(), warehouseIds);
            add(row.getSiteCode(), siteCodes);
            add(row.getSiteId(), siteIds);
            if (row.getLotTransactionTransferDTO() != null) {
                LotTransactionTransferDTO target = row.getLotTransactionTransferDTO();
                add(target.getItemCode(), itemCodes);
                add(target.getItemId(), itemIds);
                add(target.getLocationCode(), locationCodes);
                add(target.getLocationId(), locationIds);
                add(target.getLocationCode(), warehouseCodes);
                add(target.getWarehouseCode(), warehouseCodes);
                add(target.getWarehouseId(), warehouseIds);
                add(target.getSiteCode(), siteCodes);
                add(target.getSiteId(), siteIds);
            }
        });

        Map<String, ItemDTO> itemsByCode = new HashMap<>(response.getItemDTOMap());
        Map<String, ItemDTO> itemsFromDatabase = itemService.findMapByCodes(context, itemCodes);
        if (ObjectUtils.isNotEmpty(itemsFromDatabase)) {
            itemsByCode.putAll(itemsFromDatabase);
        }
        Map<Long, ItemDTO> itemsById = Optional.ofNullable(
                itemService.findMapByIds(context, itemIds)).orElseGet(Map::of);
        itemsById.values().stream()
                .filter(Objects::nonNull)
                .filter(item -> ObjectUtils.isNotEmpty(item.getCode()))
                .forEach(item -> itemsByCode.putIfAbsent(item.getCode(), item));

        Map<String, LotMasterDTO> lotsByCode = new HashMap<>(response.getLotMasterDTOMap());
        lotsByCode.putAll(lotMasterRepo
                .findByCompanyIdAndCodeIn(context.getCompanyId(), lotCodes)
                .map(entity -> MapperUtils.copy(entity, new LotMasterDTO()))
                .collect(Collectors.toMap(LotMasterDTO::getCode, Function.identity(), (a, b) -> a)));
        Map<Long, LotMasterDTO> lotsById = lotMasterRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds).stream()
                .map(entity -> MapperUtils.copy(entity, new LotMasterDTO()))
                .collect(Collectors.toMap(LotMasterDTO::getId, Function.identity(), (a, b) -> a));
        lotsById.values().forEach(lot -> lotsByCode.putIfAbsent(lot.getCode(), lot));

        lotsByCode.values().forEach(lot -> {
            add(lot.getLocationCode(), locationCodes);
            add(lot.getLocationId(), locationIds);
            add(lot.getWarehouseCode(), warehouseCodes);
            add(lot.getSiteCode(), siteCodes);
        });

        Map<String, WarehouseLocationDTO> locationsByCode =
                new HashMap<>(response.getWarehouseLocationDTOMap());
        locationsByCode.putAll(warehouseLocationService.findMapByCodes(context, locationCodes));
        Map<Long, WarehouseLocationDTO> locationsById =
                new HashMap<>(warehouseLocationService.findMapByIds(context, locationIds));
        locationsById.values().forEach(location -> locationsByCode.putIfAbsent(location.getCode(), location));

        locationsByCode.values().forEach(location -> {
            add(location.getWarehouseCode(), warehouseCodes);
            add(location.getSiteCode(), siteCodes);
        });

        Map<String, WarehouseDTO> warehousesByCode =
                new HashMap<>(response.getWarehouseDTOMap());
        Map<String, WarehouseDTO> warehousesFromDatabase =
                warehouseService.findMapByCodes(context, warehouseCodes);
        if (ObjectUtils.isNotEmpty(warehousesFromDatabase)) {
            warehousesByCode.putAll(warehousesFromDatabase);
        }
        Map<Long, WarehouseDTO> warehousesById = Optional.ofNullable(
                warehouseService.findMapByIds(context, warehouseIds)).orElseGet(Map::of);
        warehousesById.values().stream()
                .filter(Objects::nonNull)
                .filter(warehouse -> ObjectUtils.isNotEmpty(warehouse.getCode()))
                .forEach(warehouse -> warehousesByCode.putIfAbsent(warehouse.getCode(), warehouse));
        warehousesByCode.values().forEach(warehouse -> add(warehouse.getSiteCode(), siteCodes));

        Map<String, SiteDTO> sitesByCode = new HashMap<>(response.getSiteDTOMap());
        Map<String, SiteDTO> sitesFromDatabase = siteService.findMapByCodes(context, siteCodes);
        if (ObjectUtils.isNotEmpty(sitesFromDatabase)) {
            sitesByCode.putAll(sitesFromDatabase);
        }
        Map<Long, SiteDTO> sitesById = Optional.ofNullable(
                siteService.findMapByIds(context, siteIds)).orElseGet(Map::of);
        sitesById.values().stream()
                .filter(Objects::nonNull)
                .filter(site -> ObjectUtils.isNotEmpty(site.getCode()))
                .forEach(site -> sitesByCode.putIfAbsent(site.getCode(), site));

        response.setItemDTOMap(itemsByCode);
        response.setLotMasterDTOMap(lotsByCode);
        response.setLotMasterDTOs(new ArrayList<>(lotsByCode.values()));
        response.setWarehouseLocationDTOMap(locationsByCode);
        response.setWarehouseDTOMap(warehousesByCode);
        response.setSiteDTOMap(sitesByCode);
    }

    private ResolvedPlace resolvePlace(
            String warehouseCode, Long warehouseId, String siteCode, Long siteId,
            WarehouseLocationDTO location, RefTransactionResponse refs
    ) {
        WarehouseDTO warehouse = location == null
                ? resolve(warehouseCode, warehouseId,
                refs.getWarehouseDTOMap(), refs.getWarehouseDTOByIdMap())
                : refs.getWarehouseDTOMap().get(location.getWarehouseCode());
        String resolvedSiteCode = location != null ? location.getSiteCode()
                : (warehouse != null ? warehouse.getSiteCode() : siteCode);
        SiteDTO site = resolve(resolvedSiteCode, siteId,
                refs.getSiteDTOMap(), refs.getSiteDTOByIdMap());
        return new ResolvedPlace(site, warehouse, location);
    }

    private InvTransactionDTO storageOf(
            String siteCode, Long siteId,
            String warehouseCode, Long warehouseId,
            String locationCode, Long locationId
    ) {
        return InvTransactionDTO.builder()
                .siteCode(siteCode).siteId(siteId)
                .warehouseCode(warehouseCode).warehouseId(warehouseId)
                .locationCode(locationCode).locationId(locationId)
                .build();
    }

    private void applyStorage(LotTransactionDTO target, InvTransactionDTO source) {
        target.setSiteCode(source.getSiteCode());
        target.setSiteId(source.getSiteId());
        target.setWarehouseCode(source.getWarehouseCode());
        target.setWarehouseId(source.getWarehouseId());
        target.setLocationCode(source.getLocationCode());
        target.setLocationId(source.getLocationId());
        target.setLocationType(source.getLocationType());
    }

    private void applyStorage(
            LotTransactionTransferDTO target,
            InvTransactionDTO source
    ) {
        target.setSiteCode(source.getSiteCode());
        target.setSiteId(source.getSiteId());
        target.setWarehouseCode(source.getWarehouseCode());
        target.setWarehouseId(source.getWarehouseId());
        target.setLocationCode(source.getLocationCode());
        target.setLocationId(source.getLocationId());
        target.setLocationType(source.getLocationType());
    }

    private boolean matchesLotSource(
            LotTransactionDTO source,
            ItemDTO item,
            LotMasterDTO lot
    ) {
        if (!sameReference(
                source.getItemId(), item.getId(),
                source.getItemCode(), item.getCode())) {
            return false;
        }
        if (!sameReference(
                lot.getItemId(), item.getId(),
                lot.getItemCode(), item.getCode())) {
            return false;
        }
        if (!sameReference(
                source.getSiteId(), lot.getSiteId(),
                source.getSiteCode(), lot.getSiteCode())) {
            return false;
        }
        if (!sameReference(
                source.getWarehouseId(), lot.getWarehouseId(),
                source.getWarehouseCode(), lot.getWarehouseCode())) {
            return false;
        }
        return source.getLocationId() == null
                || sameReference(
                source.getLocationId(), lot.getLocationId(),
                source.getLocationCode(), lot.getLocationCode());
    }

    private boolean sameStorage(
            LotTransactionDTO source,
            LotTransactionTransferDTO target
    ) {
        return sameReference(
                source.getWarehouseId(), target.getWarehouseId(),
                source.getWarehouseCode(), target.getWarehouseCode())
                && Objects.equals(source.getLocationId(), target.getLocationId());
    }

    private boolean sameReference(
            Long firstId, Long secondId,
            String firstCode, String secondCode
    ) {
        if (firstId != null && secondId != null) {
            return Objects.equals(firstId, secondId);
        }
        return ObjectUtils.isNotEmpty(firstCode)
                && Objects.equals(firstCode, secondCode);
    }

    private record ResolvedPlace(SiteDTO site, WarehouseDTO warehouse, WarehouseLocationDTO location) {
    }

}
