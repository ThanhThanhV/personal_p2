package com.xdp.inv.wms.request.mapper;

import com.xdp.inv.wms.request.dto.WmsPickingLocationOptionDTO;
import com.xdp.inv.wms.request.dto.WmsPickingReferenceLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Chuyển dòng yêu cầu REQ-GI thành các dòng Picking theo vị trí và lô.
 */
@Component
public class WmsPickingReferenceMapper {

    public List<WmsPickingReferenceLineDTO> expand(
            WmsRequestHeader header,
            List<WmsRequestLineRefDTO> lines
    ) {
        return lines.stream()
                .flatMap(line -> {
                    List<WmsPickingLocationOptionDTO> validOptions =
                            Optional.ofNullable(line.getLocationOptions())
                                    .orElse(List.of())
                                    .stream()
                                    .filter(option -> option.getSuggestedQuantity() != null
                                            && option.getSuggestedQuantity()
                                            .compareTo(ApplicationConstants.EPSILON) > 0)
                                    .toList();
                    if (!validOptions.isEmpty()) {
                        return validOptions.stream().map(option -> WmsPickingReferenceLineDTO.builder()
                                .rowKey(line.getId() + ":"
                                        + option.getFromLocationId() + ":"
                                        + option.getLotId())
                                .requestHeaderId(header.getId())
                                .requestHeaderCode(header.getCode())
                                .requestLineId(line.getId())
                                .refType(ApplicationConstants.WmsRefType.REQ_GI.getCode())
                                .refId(line.getId())
                                .requestAllocationIds(line.getAllocationIds())
                                .itemId(line.getItemId())
                                .itemCode(line.getItemCode())
                                .itemName(line.getItemName())
                                .siteId(line.getSiteId())
                                .siteCode(line.getSiteCode())
                                .warehouseId(line.getWarehouseId())
                                .warehouseCode(line.getWarehouseCode())
                                .unit(line.getUnit())
                                .fromLocationId(option.getFromLocationId())
                                .fromLocationCode(option.getFromLocationCode())
                                .fromLocationName(option.getFromLocationName())
                                .locationType(option.getLocationType())
                                .lotId(option.getLotId())
                                .lotCode(option.getLotCode())
                                .locationLotCode(option.getLocationLotCode())
                                .toLocationId(line.getToLocationId())
                                .toLocationCode(line.getToLocationCode())
                                .toLocationName(line.getToLocationName())
                                .inventoryLocationId(line.getInventoryLocationId())
                                .inventoryLocationCode(line.getInventoryLocationCode())
                                .inventoryLocationName(line.getInventoryLocationName())
                                .physicalAvailable(option.getPhysicalAvailable())
                                .suggestedQuantity(option.getSuggestedQuantity())
                                .requestedQuantity(line.getReqQuantity())
                                .plannedQuantity(line.getPlannedQuantity())
                                .pickedQuantity(line.getPickedQuantity())
                                .remainingToPlan(line.getRemainingToPlan())
                                .build());
                    } else {
                        return Stream.of(WmsPickingReferenceLineDTO.builder()
                                .rowKey(line.getId() + ":"
                                        + line.getFromLocationId() + ":"
                                        + line.getLotId())
                                .requestHeaderId(header.getId())
                                .requestHeaderCode(header.getCode())
                                .requestLineId(line.getId())
                                .refType(ApplicationConstants.WmsRefType.REQ_GI.getCode())
                                .refId(line.getId())
                                .requestAllocationIds(line.getAllocationIds())
                                .itemId(line.getItemId())
                                .itemCode(line.getItemCode())
                                .itemName(line.getItemName())
                                .siteId(line.getSiteId())
                                .siteCode(line.getSiteCode())
                                .warehouseId(line.getWarehouseId())
                                .warehouseCode(line.getWarehouseCode())
                                .unit(line.getUnit())
                                .fromLocationId(line.getFromLocationId())
                                .fromLocationCode(line.getFromLocationCode())
                                .fromLocationName(line.getFromLocationName())
                                .lotId(line.getLotId())
                                .lotCode(line.getLotCode())
                                .toLocationId(line.getToLocationId())
                                .toLocationCode(line.getToLocationCode())
                                .toLocationName(line.getToLocationName())
                                .inventoryLocationId(line.getInventoryLocationId())
                                .inventoryLocationCode(line.getInventoryLocationCode())
                                .inventoryLocationName(line.getInventoryLocationName())
                                .physicalAvailable(BigDecimal.ZERO)
                                .suggestedQuantity(line.getRemainingToPlan() != null ? BigDecimal.valueOf(line.getRemainingToPlan()) : BigDecimal.ZERO)
                                .requestedQuantity(line.getReqQuantity())
                                .plannedQuantity(line.getPlannedQuantity())
                                .pickedQuantity(line.getPickedQuantity())
                                .remainingToPlan(line.getRemainingToPlan())
                                .build());
                    }
                })
                .toList();
    }
}
