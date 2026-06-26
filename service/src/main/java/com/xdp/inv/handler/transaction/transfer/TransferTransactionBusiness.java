package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
@Component
public class TransferTransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final TransferTransactionHandler handler;

    @Autowired
    public TransferTransactionBusiness(TransferTransactionHandler handler) {
        this.handler = handler;
    }

    protected LotService lotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    protected ItemExchangeService itemExchangeService() {
        return StaticContextAccessor.getBean(ItemExchangeService.class);
    }

    @Setter
    @Getter
    private static class LocationDetails {
        Long siteId;
        String siteCode;
        Long warehouseId;
        String warehouseCode;
        Long locationId;
        String locationCode;
        String locationType;
    }

    @Override
    protected void processRecord(
            RequestContext context,
            InvHeader header,
            InvTransactionDTO record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long id = record.getId();
        Long checkId = record.getCheckId();
        Long itemId = record.getItemId();

        ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemId, new ItemDTO());
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found);
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_check_with_stock);
            return;
        }
        record.setItemCode(itemDTO.getCode());
        record.setPricingMethod(itemDTO.getPricingMethod());

        // Resolve source location
        LocationDetails sourceDetails = new LocationDetails();
        Long sourceWarehouseId = resolveAndValidateLocation(
                context, record.getLocationId(), true, checkId,
                refResponse, showError, infoMessages, sourceDetails
        );

        if (sourceWarehouseId == null) {
            return;
        }

        // Set resolved source fields on record
        record.setSiteId(sourceDetails.getSiteId());
        record.setSiteCode(sourceDetails.getSiteCode());
        record.setWarehouseId(sourceDetails.getWarehouseId());
        record.setWarehouseCode(sourceDetails.getWarehouseCode());
        record.setLocationId(sourceDetails.getLocationId());
        record.setLocationCode(sourceDetails.getLocationCode());
        record.setLocationType(sourceDetails.getLocationType());

        // Resolve target location
        Long targetLocationId = null;
        if (ObjectUtils.isNotEmpty(record.getLotTransactions())) {
            for (LotTransactionDTO lotTx : record.getLotTransactions()) {
                if (lotTx.getLotTransactionTransferDTO() != null) {
                    targetLocationId = lotTx.getLotTransactionTransferDTO().getLocationId();
                    if (targetLocationId != null) {
                        break;
                    }
                }
            }
        }

        if (targetLocationId == null && record.getData() != null) {
            Object toLocVal = record.getData().get("toLocationId");
            if (toLocVal != null) {
                targetLocationId = Long.valueOf(toLocVal.toString());
            }
        }

        LocationDetails targetDetails = new LocationDetails();
        Long targetWarehouseId = resolveAndValidateLocation(
                context, targetLocationId, false, checkId,
                refResponse, showError, infoMessages, targetDetails
        );

        if (targetWarehouseId == null) {
            return;
        }

        // Resolve or generate refCode (transferCode)
        String transferCode = record.getRefCode();
        if (ObjectUtils.isEmpty(transferCode)) {
            transferCode = "TRANSFER_" + SnowflakeId.getInstance().nextId();
            record.setRefCode(transferCode);
        }

        // Create or update source InvTransactionDTO
        InvTransactionDTO tempSrcTransaction = refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(tempSrcTransaction)) {
            record.setInvHeaderId(header.getId());
            tempSrcTransaction = InvTransactionDTO.create(context, header.getTransaction(), record);
            tempSrcTransaction.setNew(true);
        } else {
            tempSrcTransaction.update(context, header.getTransaction(), record);
            tempSrcTransaction.setNew(false);
        }
        tempSrcTransaction.setCheckId(checkId);
        tempSrcTransaction.setRefCode(transferCode);
        final InvTransactionDTO srcTransaction = tempSrcTransaction;

        // Find or create target InvTransactionDTO
        String finalTransferCode = transferCode;
        InvTransactionDTO targetTransaction = refResponse.getInvTransactionDTOMap().values().stream()
                .filter(t -> Objects.equals(t.getRefCode(), finalTransferCode) && !Objects.equals(t.getId(), srcTransaction.getId()))
                .findFirst()
                .orElse(null);

        if (targetTransaction == null) {
            targetTransaction = MapperUtils.copy(srcTransaction, new InvTransactionDTO());
            targetTransaction.setId(SnowflakeId.getInstance().nextId());
            targetTransaction.setNew(true);
        } else {
            targetTransaction.setItemId(srcTransaction.getItemId());
            targetTransaction.setItemCode(srcTransaction.getItemCode());
            targetTransaction.setItemName(srcTransaction.getItemName());
            targetTransaction.setUnit(srcTransaction.getUnit());
            targetTransaction.setUnitBase(srcTransaction.getUnitBase());
            targetTransaction.setQuantity(srcTransaction.getQuantity());
            targetTransaction.setUnitCost(srcTransaction.getUnitCost());
            targetTransaction.setTotalAmount(srcTransaction.getTotalAmount());
            targetTransaction.setRefCode(finalTransferCode);
            targetTransaction.setInvHeaderId(srcTransaction.getInvHeaderId());
            targetTransaction.setTransCode(srcTransaction.getTransCode());
            targetTransaction.setState(srcTransaction.getState());
            targetTransaction.setDescription(srcTransaction.getDescription());
            targetTransaction.setStatus(srcTransaction.getStatus());
            targetTransaction.setNew(false);
        }

        // Update target details
        targetTransaction.setSiteId(targetDetails.getSiteId());
        targetTransaction.setSiteCode(targetDetails.getSiteCode());
        targetTransaction.setWarehouseId(targetDetails.getWarehouseId());
        targetTransaction.setWarehouseCode(targetDetails.getWarehouseCode());
        targetTransaction.setLocationId(targetDetails.getLocationId());
        targetTransaction.setLocationCode(targetDetails.getLocationCode());
        targetTransaction.setLocationType(targetDetails.getLocationType());

        // Put source & target in DTO map
        refResponse.getInvTransactionDTOMap().put(srcTransaction.getId(), srcTransaction);
        refResponse.getInvTransactionDTOMap().put(targetTransaction.getId(), targetTransaction);

        // If updating an existing record, mark old lot transactions for deletion
        if (!srcTransaction.isNew()) {
            refResponse.getDeleteTransactionIds().add(srcTransaction.getId());
            refResponse.getDeleteTransactionIds().add(targetTransaction.getId());
        }

        // Base unit conversion
        Double baseQuantity = Optional.ofNullable(record.getQuantity()).orElse(0.0);
        String baseUnit = record.getUnit();
        if (!Objects.equals(record.getUnit(), itemDTO.getUnit()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = itemExchangeService()
                    .convertQuantity(context, record.getItemId(), record.getUnit(), itemDTO.getUnit(), record.getQuantity());
            baseUnit = itemDTO.getUnit();
        }
        srcTransaction.setUnitBase(baseUnit);
        srcTransaction.setBaseQuantity(baseQuantity);
        targetTransaction.setUnitBase(baseUnit);
        targetTransaction.setBaseQuantity(baseQuantity);

        // Process lot transactions (source and target)
        if (ObjectUtils.isNotEmpty(record.getLotTransactions())) {
            for (LotTransactionDTO lotTx : record.getLotTransactions()) {
                LotMasterDTO lotMasterDTO = refResponse.getLotMasterDTOMap().get(lotTx.getLotId());
                if (ObjectUtils.isEmpty(lotMasterDTO)) {
                    handleInfoMessages(showError, infoMessages, checkId, "lotMasters",
                            ApplicationConstants.ValidationCode.lot_master_validate_not_found);
                    continue;
                }

                // Source Lot Transaction
                LotTransactionDTO srcLotTx = refResponse.getLotTransactionDTOMap().get(lotTx.getId());
                if (srcLotTx == null) {
                    srcLotTx = LotTransactionDTO.create(
                            context, header.getId(), header.getTransCode(), header.getTransaction(),
                            srcTransaction, lotMasterDTO, lotTx.getQuantity()
                    );
                    srcLotTx.setNew(true);
                } else {
                    srcLotTx.setQuantity(lotTx.getQuantity());
                    srcLotTx.setUnitCost(lotTx.getUnitCost());
                    srcLotTx.updateTotalAmount();
                    srcLotTx.setNew(false);
                }
                srcLotTx.setRefCode(finalTransferCode);
                srcLotTx.setRefType(ApplicationConstants.TransferType.SOURCE.getValue());
                srcLotTx.setInvTransactionId(srcTransaction.getId());

                // Target Lot Transaction
                LotTransactionDTO targetLotTx = refResponse.getLotTransactionDTOMap().values().stream()
                        .filter(t -> Objects.equals(t.getRefCode(), finalTransferCode)
                                && Objects.equals(t.getRefType(), ApplicationConstants.TransferType.TARGET.getValue())
                                && Objects.equals(t.getLotId(), lotTx.getLotId()))
                        .findFirst()
                        .orElse(null);

                if (targetLotTx == null) {
                    targetLotTx = MapperUtils.copy(srcLotTx, new LotTransactionDTO());
                    targetLotTx.setId(SnowflakeId.getInstance().nextId());
                    targetLotTx.setNew(true);
                } else {
                    targetLotTx.setQuantity(srcLotTx.getQuantity());
                    targetLotTx.setUnitCost(srcLotTx.getUnitCost());
                    targetLotTx.updateTotalAmount();
                    targetLotTx.setNew(false);
                }
                targetLotTx.setRefType(ApplicationConstants.TransferType.TARGET.getValue());
                targetLotTx.setInvTransactionId(targetTransaction.getId());
                targetLotTx.setSiteId(targetDetails.getSiteId());
                targetLotTx.setSiteCode(targetDetails.getSiteCode());
                targetLotTx.setWarehouseId(targetDetails.getWarehouseId());
                targetLotTx.setWarehouseCode(targetDetails.getWarehouseCode());
                targetLotTx.setLocationId(targetDetails.getLocationId());
                targetLotTx.setLocationCode(targetDetails.getLocationCode());
                targetLotTx.setLocationType(targetDetails.getLocationType());

                // Set lotTransactionTransferDTO on source lot transaction for FE alignment
                LotTransactionTransferDTO lotTransferDTO = LotTransactionTransferDTO.builder()
                        .id(targetLotTx.getId())
                        .refCode(finalTransferCode)
                        .refType(ApplicationConstants.TransferType.TARGET.getValue())
                        .siteId(targetDetails.getSiteId())
                        .siteCode(targetDetails.getSiteCode())
                        .warehouseId(targetDetails.getWarehouseId())
                        .warehouseCode(targetDetails.getWarehouseCode())
                        .locationId(targetDetails.getLocationId())
                        .locationCode(targetDetails.getLocationCode())
                        .locationType(targetDetails.getLocationType())
                        .unit(lotTx.getUnit())
                        .quantity(lotTx.getQuantity())
                        .unitCost(lotTx.getUnitCost())
                        .build();
                srcLotTx.setLotTransactionTransferDTO(lotTransferDTO);

                refResponse.getLotTransactionDTOMap().put(srcLotTx.getId(), srcLotTx);
                refResponse.getLotTransactionDTOMap().put(targetLotTx.getId(), targetLotTx);
            }
        }
    }

    private Long resolveAndValidateLocation(
            RequestContext context,
            Long locationId,
            boolean isSource,
            Long checkId,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            LocationDetails targetDetails
    ) {
        String locationField = isSource ? "location" : "toLocation";
        String warehouseField = isSource ? "warehouse" : "toWarehouse";

        if (ObjectUtils.isEmpty(locationId)) {
            handleInfoMessages(showError, infoMessages, checkId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
            return null;
        }

        Long warehouseId = null;
        String locationType = "";
        String locationCode = "";
        String siteCode = "";
        Long siteId = null;

        WarehouseLocationDTO location = refResponse.getWarehouseLocationDTOMap().get(locationId);
        if (ObjectUtils.isNotEmpty(location)) {
            warehouseId = location.getWarehouseId();
            if (Boolean.FALSE.equals(location.getIsLeaf())) {
                handleInfoMessages(showError, infoMessages, checkId, locationField,
                        ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            }
            locationType = location.getType();
            locationCode = location.getCode();
        } else {
            WarehouseDTO warehouse = refResponse.getWarehouseDTOMap().get(locationId);
            if (warehouse != null && ObjectUtils.isNotEmpty(warehouse.getId())) {
                warehouseId = warehouse.getId();
                locationId = warehouseId; // Treat warehouse as location if not a specific location
                locationCode = warehouse.getCode();
                locationType = warehouse.getType();
            } else {
                handleInfoMessages(showError, infoMessages, checkId, locationField,
                        ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                return null;
            }
        }

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseId, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getId())) {
            handleInfoMessages(showError, infoMessages, checkId, warehouseField,
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return null;
        }

        siteId = warehouseDTO.getSiteId();
        siteCode = warehouseDTO.getSiteCode();

        String configWarehouse = warehouseDTO.getMaxLocationType();
        if (ObjectUtils.isNotEmpty(configWarehouse)) {
            boolean isSameLocation = Objects.equals(locationId, warehouseId);
            String targetType = isSameLocation ? warehouseDTO.getType() : locationType;
            String errField = isSameLocation ? warehouseField : locationField;

            if (!configWarehouse.equalsIgnoreCase(targetType)) {
                handleInfoMessages(
                        showError, infoMessages, checkId, errField,
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                        configWarehouse
                );
            }
        }

        targetDetails.setWarehouseId(warehouseId);
        targetDetails.setWarehouseCode(warehouseDTO.getCode());
        targetDetails.setLocationId(locationId);
        targetDetails.setLocationCode(locationCode);
        targetDetails.setLocationType(locationType);
        targetDetails.setSiteId(siteId);
        targetDetails.setSiteCode(siteCode);

        return warehouseId;
    }
}
