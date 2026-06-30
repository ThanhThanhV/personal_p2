package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
        String itemCode = record.getItemCode();

        ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemCode, new ItemDTO());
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
        String sourceWarehouseCode = resolveAndValidateLocation(
                context, record.getLocationCode(), true, checkId,
                refResponse, showError, infoMessages, sourceDetails
        );

        if (sourceWarehouseCode == null) {
            return;
        }

        // Set resolved source fields on record
        record.setSiteCode(sourceDetails.getSiteCode());
        record.setWarehouseCode(sourceDetails.getWarehouseCode());
        record.setLocationCode(sourceDetails.getLocationCode());
        record.setLocationType(sourceDetails.getLocationType());

        // Resolve target location
        String targetLocationCode = null;
        if (ObjectUtils.isNotEmpty(record.getLotTransactions())) {
            for (LotTransactionDTO lotTx : record.getLotTransactions()) {
                if (lotTx.getLotTransactionTransferDTO() != null) {
                    targetLocationCode = lotTx.getLotTransactionTransferDTO().getLocationCode();
                    if (targetLocationCode != null) {
                        break;
                    }
                }
            }
        }

        if (targetLocationCode == null && record.getData() != null) {
            Object toLocVal = record.getData().get("toLocationCode");
            if (toLocVal != null) {
                targetLocationCode = toLocVal.toString();
            }
        }

        LocationDetails targetDetails = new LocationDetails();
        String targetWarehouseCode = resolveAndValidateLocation(
                context, targetLocationCode, false, checkId,
                refResponse, showError, infoMessages, targetDetails
        );

        if (targetWarehouseCode == null) {
            return;
        }

        // Validate: No transfer from warehouse to location or vice versa
        boolean isSourceWarehouse = Objects.equals(sourceDetails.getWarehouseCode(), sourceDetails.getLocationCode());
        boolean isTargetWarehouse = Objects.equals(targetDetails.getWarehouseCode(), targetDetails.getLocationCode());
        if (isSourceWarehouse != isTargetWarehouse) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type);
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
        tempSrcTransaction.setSiteCode(sourceDetails.getSiteCode());
        tempSrcTransaction.setWarehouseCode(sourceDetails.getWarehouseCode());
        tempSrcTransaction.setLocationCode(sourceDetails.getLocationCode());
        tempSrcTransaction.setLocationType(sourceDetails.getLocationType());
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
        targetTransaction.setSiteCode(targetDetails.getSiteCode());
        targetTransaction.setWarehouseCode(targetDetails.getWarehouseCode());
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
        BigDecimal baseQuantity = Optional.ofNullable(record.getQuantity()).orElse(BigDecimal.ZERO);
        String baseUnit = record.getUnit();
        if (!Objects.equals(record.getUnit(), itemDTO.getUnit()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = itemExchangeService()
                    .convertQuantity(context, record.getItemCode(), record.getUnit(), itemDTO.getUnit(), record.getQuantity());
            baseUnit = itemDTO.getUnit();
        }
        srcTransaction.setUnitBase(baseUnit);
        srcTransaction.setBaseQuantity(baseQuantity);
        targetTransaction.setUnitBase(baseUnit);
        targetTransaction.setBaseQuantity(baseQuantity);

        // Process lot transactions (source and target)
        if (ObjectUtils.isNotEmpty(record.getLotTransactions())) {
            for (LotTransactionDTO lotTx : record.getLotTransactions()) {
                LotMasterDTO lotMasterDTO = refResponse.getLotMasterDTOMap().get(lotTx.getLotCode());
                if (ObjectUtils.isEmpty(lotMasterDTO)) {
                    handleInfoMessages(showError, infoMessages, checkId, "lotMasters",
                            ApplicationConstants.ValidationCode.lot_master_validate_not_found);
                    continue;
                }

                BigDecimal checkQty = lotTx.getQuantity();
                if (!Objects.equals(lotTx.getUnit(), lotMasterDTO.getUnit())) {
                    checkQty = itemExchangeService().convertQuantity(
                            context, record.getItemCode(), lotTx.getUnit(), lotMasterDTO.getUnit(), lotTx.getQuantity()
                    );
                }
                if (checkQty.compareTo(lotMasterDTO.getAvailable()) > 0) {
                    handleInfoMessages(showError, infoMessages, checkId, "lotTransactions",
                            ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability);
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
                srcLotTx.setSiteCode(sourceDetails.getSiteCode());
                srcLotTx.setWarehouseCode(sourceDetails.getWarehouseCode());
                srcLotTx.setLocationCode(sourceDetails.getLocationCode());
                srcLotTx.setLocationType(sourceDetails.getLocationType());

                // Target Lot Transaction
                LotTransactionDTO targetLotTx = refResponse.getLotTransactionDTOMap().values().stream()
                        .filter(t -> Objects.equals(t.getRefCode(), finalTransferCode)
                                && Objects.equals(t.getRefType(), ApplicationConstants.TransferType.TARGET.getValue())
                                && Objects.equals(t.getLotCode(), lotTx.getLotCode()))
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
                targetLotTx.setSiteCode(targetDetails.getSiteCode());
                targetLotTx.setWarehouseCode(targetDetails.getWarehouseCode());
                targetLotTx.setLocationCode(targetDetails.getLocationCode());
                targetLotTx.setLocationType(targetDetails.getLocationType());

                // Set lotTransactionTransferDTO on source lot transaction for FE alignment
                LotTransactionTransferDTO lotTransferDTO = LotTransactionTransferDTO.builder()
                        .id(targetLotTx.getId())
                        .refCode(finalTransferCode)
                        .refType(ApplicationConstants.TransferType.TARGET.getValue())
                        .siteCode(targetDetails.getSiteCode())
                        .warehouseCode(targetDetails.getWarehouseCode())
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

    private String resolveAndValidateLocation(
            RequestContext context,
            String locationCode,
            boolean isSource,
            Long checkId,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            LocationDetails targetDetails
    ) {
        String locationField = isSource ? "location" : "toLocation";
        String warehouseField = isSource ? "warehouse" : "toWarehouse";

        if (ObjectUtils.isEmpty(locationCode)) {
            handleInfoMessages(showError, infoMessages, checkId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
            return null;
        }

        String locationType = "";
        String warehouseCode = null;
        String siteCode = "";

        WarehouseLocationDTO location = refResponse.getWarehouseLocationDTOMap().get(locationCode);
        if (ObjectUtils.isNotEmpty(location)) {
            warehouseCode = location.getWarehouseCode();
            if (location.getLevel() != null && location.getLevel() > 0) {
                if (Boolean.FALSE.equals(location.getIsLeaf())) {
                    handleInfoMessages(showError, infoMessages, checkId, locationField,
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                }
            }
            locationType = location.getType();
            locationCode = location.getCode();
        } else {
            WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().get(locationCode);
            if (ObjectUtils.isNotEmpty(warehouseDTO)) {
                warehouseCode = warehouseDTO.getCode();
                locationCode = warehouseDTO.getCode();
                locationType = Optional.ofNullable(warehouseDTO.getType())
                        .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
            } else {
                handleInfoMessages(showError, infoMessages, checkId, locationField,
                        ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                return null;
            }
        }

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseCode, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getCode())) {
            handleInfoMessages(showError, infoMessages, checkId, warehouseField,
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return null;
        }

        siteCode = warehouseDTO.getSiteCode();

        String configWarehouse = warehouseDTO.getMaxLocationType();
        if (ObjectUtils.isNotEmpty(configWarehouse) && location != null) {
            boolean isSameLocation = Objects.equals(locationCode, warehouseCode);
            String targetType = location.getType();
            String errField = isSameLocation ? warehouseField : locationField;

            if (!configWarehouse.equalsIgnoreCase(targetType)) {
                handleInfoMessages(
                        showError, infoMessages, checkId, errField,
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                        configWarehouse
                );
            }
        }

        targetDetails.setWarehouseCode(warehouseDTO.getCode());
        targetDetails.setLocationCode(locationCode);
        targetDetails.setLocationType(locationType);
        targetDetails.setSiteCode(siteCode);

        return warehouseCode;
    }

}
