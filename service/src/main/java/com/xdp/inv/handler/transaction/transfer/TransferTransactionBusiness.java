package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.xdp.inv.utils.MapUtils.resolve;
import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

/**
 * Nghiệp vụ tạo cặp lot trực tiếp của điều chuyển V1.
 *
 * @deprecated Dùng {@code TransferV2TransactionBusiness}; V2 lập một
 * {@code InvTransaction} rồi tự sinh một hoặc nhiều cặp lot.
 */
@Deprecated(since = "Transfer V2", forRemoval = true)
@Component
public class TransferTransactionBusiness extends AbstractBusinessHandler<LotTransactionDTO> {

    @Override
    protected boolean validateCommon(
            InvHeader header, LotTransactionDTO record, boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        boolean valid = super.validateCommon(header, record, showError, infoMessages);
        Long checkId = Optional.ofNullable(record.getCheckId()).orElse(record.getId());
        if (ObjectUtils.isEmpty(record.getLotCode()) && record.getLotId() == null) {
            handleInfoMessages(showError, infoMessages, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }
        return valid;
    }

    @Override
    protected void processRecord(
            RequestContext context, InvHeader header, LotTransactionDTO request,
            RefTransactionResponse refs, boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long checkId = Optional.ofNullable(request.getCheckId()).orElse(request.getId());
        ItemDTO item = resolve(request.getItemCode(), request.getItemId(),
                refs.getItemDTOMap(), refs.getItemDTOByIdMap());
        LotMasterDTO lot = resolve(request.getLotCode(), request.getLotId(),
                refs.getLotMasterDTOMap(), refs.getLotMasterDTOByIdMap());
        if (item == null) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found_detail,
                    ValidateUtils.referenceValue(request.getItemCode(), request.getItemId()));
            return;
        }
        if (lot == null) {
            handleInfoMessages(showError, infoMessages, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            return;
        }
        if (request.getQuantity() == null
                || request.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            handleInfoMessages(showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity);
            return;
        }

        LotTransactionTransferDTO requestedTarget = request.getLotTransactionTransferDTO();
        if (requestedTarget == null) {
            handleInfoMessages(showError, infoMessages, checkId, "lotTransactionTransferDTO",
                    ApplicationConstants.ValidationCode.data_not_found);
            return;
        }
        if (!validateAndNormalizeUnit(
                requestedTarget.getUnit(), requestedTarget::setUnit,
                checkId, "toUnit", showError, infoMessages
        )) {
            return;
        }
        ItemDTO targetItem = ObjectUtils.isNotEmpty(requestedTarget.getItemCode())
                || requestedTarget.getItemId() != null
                ? resolve(requestedTarget.getItemCode(), requestedTarget.getItemId(),
                    refs.getItemDTOMap(), refs.getItemDTOByIdMap())
                : item;
        if (targetItem == null) {
            handleInfoMessages(showError, infoMessages, checkId, "toItem",
                    ApplicationConstants.ValidationCode.item_validate_not_found_detail,
                    ValidateUtils.referenceValue(requestedTarget.getItemCode(), requestedTarget.getItemId()));
            return;
        }

        InvTransactionDTO sourceStorage = storageOf(
                request.getSiteCode(), request.getSiteId(),
                request.getWarehouseCode(), request.getWarehouseId(),
                request.getLocationCode(), request.getLocationId());
        ValidateUtils.resolveWarehouseOrLocation(
                context, sourceStorage, refs, showError, infoMessages,
                checkId, "location", null);

        InvTransactionDTO targetStorage = storageOf(
                requestedTarget.getSiteCode(), requestedTarget.getSiteId(),
                requestedTarget.getWarehouseCode(), requestedTarget.getWarehouseId(),
                requestedTarget.getLocationCode(), requestedTarget.getLocationId());
        ValidateUtils.resolveWarehouseOrLocation(
                context, targetStorage, refs, showError, infoMessages,
                checkId, "toLocation", null);
        if (infoMessages.containsKey(checkId)) {
            return;
        }
        applyStorage(request, sourceStorage);
        applyStorage(requestedTarget, targetStorage);

        if (!matchesLotSource(request, item, lot)) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_location_mismatch);
            return;
        }
        if (!matchesStorageLevel(request, requestedTarget)) {
            handleInfoMessages(showError, infoMessages, checkId, "toLocation",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_location_mismatch);
            return;
        }
        if (sameStorage(request, requestedTarget)) {
            handleInfoMessages(showError, infoMessages, checkId, "toLocation",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_same_storage);
            return;
        }

        WarehouseLocationDTO sourceLocation = request.getLocationId() == null
                ? null
                : resolve(request.getLocationCode(), request.getLocationId(),
                    refs.getWarehouseLocationDTOMap(), refs.getWarehouseLocationDTOByIdMap());
        WarehouseLocationDTO targetLocation = requestedTarget.getLocationId() == null
                ? null
                : resolve(requestedTarget.getLocationCode(), requestedTarget.getLocationId(),
                    refs.getWarehouseLocationDTOMap(), refs.getWarehouseLocationDTOByIdMap());

        String sourceWarehouseCode = ObjectUtils.isNotEmpty(request.getWarehouseCode())
                ? request.getWarehouseCode() : request.getLocationCode();
        String targetWarehouseCode = ObjectUtils.isNotEmpty(requestedTarget.getWarehouseCode())
                ? requestedTarget.getWarehouseCode() : requestedTarget.getLocationCode();
        Place source = place(sourceWarehouseCode, request.getWarehouseId(),
                request.getSiteCode(), request.getSiteId(), sourceLocation, refs);
        Place target = place(targetWarehouseCode, requestedTarget.getWarehouseId(),
                requestedTarget.getSiteCode(), requestedTarget.getSiteId(), targetLocation, refs);
        if (!source.valid() || !target.valid()) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return;
        }

        String transferCode = ObjectUtils.isNotEmpty(request.getRefCode())
                ? request.getRefCode() : "TRANSFER_" + SnowflakeId.getInstance().nextId();
        LotTransactionDTO sourceRow = row(context, header, request, item, lot, source,
                transferCode, ApplicationConstants.TransferType.SOURCE.getValue());
        LotTransactionDTO targetRow = row(context, header, request, targetItem, lot, target,
                transferCode, ApplicationConstants.TransferType.TARGET.getValue());
        targetRow.setUnit(Optional.ofNullable(requestedTarget.getUnit()).orElse(targetItem.getUnit()));
        targetRow.setUnitBase(targetItem.getUnit());

        boolean sameStorageAndItem = sameReference(item.getId(), targetItem.getId(), item.getCode(), targetItem.getCode())
                && sameReference(source.site.getId(), target.site.getId(), source.site.getCode(), target.site.getCode())
                && sameReference(source.warehouse.getId(), target.warehouse.getId(), source.warehouse.getCode(), target.warehouse.getCode())
                && Objects.equals(source.location == null ? null : source.location.getId(), target.location == null ? null : target.location.getId());

        boolean isAutoFindTargetLot = header != null
                && (Boolean.TRUE.equals(header.getAutoFindTargetLot())
                    || (header.getData() != null && Boolean.TRUE.equals(header.getData().get("autoFindTargetLot"))));
        boolean hasSpecifiedTargetLot = ObjectUtils.isNotEmpty(requestedTarget.getLotCode())
                || (requestedTarget.getLotId() != null && requestedTarget.getLotId() > 0);

        LotMasterDTO targetLot = null;
        if (sameStorageAndItem && (isAutoFindTargetLot || hasSpecifiedTargetLot)) {
            targetLot = lot;
        } else if (hasSpecifiedTargetLot || isAutoFindTargetLot) {
            String requestedTargetLotCode = ObjectUtils.isNotEmpty(requestedTarget.getLotCode())
                    ? requestedTarget.getLotCode()
                    : hasSpecifiedTargetLot ? null : lot.getCode();
            targetLot = lotService().findTransferTargetLot(
                    context, targetItem.getId(), target.site.getId(), target.warehouse.getId(),
                    target.location == null ? null : target.location.getId(),
                    requestedTargetLotCode, requestedTarget.getLotId());
        }

        targetRow.setLotId(targetLot == null ? 0L : targetLot.getId());
        targetRow.setLotCode(targetLot != null ? targetLot.getCode()
                : ObjectUtils.isNotEmpty(requestedTarget.getLotCode()) ? requestedTarget.getLotCode() : lot.getCode());

        LotTransactionDTO existingSource = refs.getLotTransactionDTOMap().get(request.getId());
        if (existingSource != null) {
            sourceRow.setId(existingSource.getId());
            sourceRow.setNew(false);
        }
        LotTransactionDTO existingTarget = refs.getLotTransactionDTOMap().get(requestedTarget.getId());
        if (existingTarget != null) {
            targetRow.setId(existingTarget.getId());
            targetRow.setNew(false);
        }

        sourceRow.setLotTransactionTransferDTO(LotTransactionTransferDTO.builder()
                .id(targetRow.getId()).refCode(transferCode)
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
        boolean success = invAccountingService().processTransferAccounting(
                context, sourceRow, targetRow, item, targetItem, refs,
                showError, infoMessages, checkId
        );
        if (!success) {
            return;
        }
        refs.getLotTransactionDTOMap().put(sourceRow.getId(), sourceRow);
        refs.getLotTransactionDTOMap().put(targetRow.getId(), targetRow);
    }

    private InvAccountingService invAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
    }

    private LotService lotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    private LotTransactionDTO row(
            RequestContext context, InvHeader header, LotTransactionDTO request,
            ItemDTO item, LotMasterDTO lot, Place place, String refCode, String refType
    ) {
        LotTransactionDTO row = MapperUtils.copy(request, new LotTransactionDTO());
        row.setId(SnowflakeId.getInstance().nextId());
        row.setCheckId(request.getCheckId());
        row.setInvHeaderId(header.getId());
        row.setInvTransactionId(null);
        row.setItemCode(item.getCode()); row.setItemId(item.getId());
        row.setItemName(item.getName());
        row.setPricingMethod(item.getPricingMethod());
        row.setStandardCost(ApplicationConstants.PricingMethod.isStandardCost(item.getPricingMethod())
                ? lotService().getStandardCostSnapshot(context, lot.getId(), item.getStandardCost())
                : item.getStandardCost());
        row.setUnitBase(item.getUnit());
        row.setLotCode(lot.getCode()); row.setLotId(lot.getId());
        row.setSiteCode(place.site.getCode()); row.setSiteId(place.site.getId());
        row.setWarehouseCode(place.warehouse.getCode()); row.setWarehouseId(place.warehouse.getId());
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
        row.setRefCode(refCode); row.setRefType(refType);
        row.setTransCode(header.getTransCode());
        row.setAction(ApplicationConstants.LotAction.TRANSFER.name());
        row.setCompanyId(context.getCompanyId()); row.setCreateBy(context.getRequester());
        row.setUpdateBy(context.getRequester()); row.setCreateDate(context.getRequestTime());
        row.setModifiedDate(context.getRequestTime()); row.setStatus(ApplicationConstants.STATUS_NEW);
        row.setNew(true); row.updateTotalAmount();
        return row;
    }

    private Place place(
            String warehouseCode, Long warehouseId, String siteCode, Long siteId,
            WarehouseLocationDTO location, RefTransactionResponse refs
    ) {
        WarehouseDTO warehouse = location == null
                ? resolve(warehouseCode, warehouseId,
                refs.getWarehouseDTOMap(), refs.getWarehouseDTOByIdMap())
                : refs.getWarehouseDTOMap().get(location.getWarehouseCode());
        String actualSiteCode = location != null ? location.getSiteCode()
                : warehouse != null ? warehouse.getSiteCode() : siteCode;
        SiteDTO site = resolve(actualSiteCode, siteId,
                refs.getSiteDTOMap(), refs.getSiteDTOByIdMap());
        return new Place(site, warehouse, location);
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
        boolean sourceHasLocation = source.getLocationId() != null
                || (ObjectUtils.isNotEmpty(source.getLocationCode())
                    && !Objects.equals(source.getLocationCode(), source.getWarehouseCode()));
        boolean lotHasLocation = lot.getLocationId() != null
                || (ObjectUtils.isNotEmpty(lot.getLocationCode())
                    && !Objects.equals(lot.getLocationCode(), lot.getWarehouseCode()));

        if (sourceHasLocation != lotHasLocation) {
            return false;
        }
        if (sourceHasLocation) {
            return sameReference(
                    source.getLocationId(), lot.getLocationId(),
                    source.getLocationCode(), lot.getLocationCode());
        }
        return true;
    }

    private boolean matchesStorageLevel(
            LotTransactionDTO source,
            LotTransactionTransferDTO target
    ) {
        boolean sourceHasLocation = source.getLocationId() != null
                || (ObjectUtils.isNotEmpty(source.getLocationCode())
                    && !Objects.equals(source.getLocationCode(), source.getWarehouseCode()));
        boolean targetHasLocation = target.getLocationId() != null
                || (ObjectUtils.isNotEmpty(target.getLocationCode())
                    && !Objects.equals(target.getLocationCode(), target.getWarehouseCode()));

        return sourceHasLocation == targetHasLocation;
    }

    private boolean sameStorage(
            LotTransactionDTO source,
            LotTransactionTransferDTO target
    ) {
        boolean sameSite = sameReference(
                source.getSiteId(), target.getSiteId(),
                source.getSiteCode(), target.getSiteCode());
        boolean sameWarehouse = sameReference(
                source.getWarehouseId(), target.getWarehouseId(),
                source.getWarehouseCode(), target.getWarehouseCode());

        boolean sourceHasLocation = source.getLocationId() != null
                || (ObjectUtils.isNotEmpty(source.getLocationCode())
                    && !Objects.equals(source.getLocationCode(), source.getWarehouseCode()));
        boolean targetHasLocation = target.getLocationId() != null
                || (ObjectUtils.isNotEmpty(target.getLocationCode())
                    && !Objects.equals(target.getLocationCode(), target.getWarehouseCode()));

        if (sourceHasLocation != targetHasLocation) {
            return false;
        }

        boolean sameLocation = sourceHasLocation
                ? sameReference(source.getLocationId(), target.getLocationId(),
                                source.getLocationCode(), target.getLocationCode())
                : true;

        return sameSite && sameWarehouse && sameLocation;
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

    private record Place(SiteDTO site, WarehouseDTO warehouse, WarehouseLocationDTO location) {
        boolean valid() { return site != null && warehouse != null; }
    }
}
