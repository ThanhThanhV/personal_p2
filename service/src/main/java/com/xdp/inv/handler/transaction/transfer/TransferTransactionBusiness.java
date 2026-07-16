package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.ValidateUtils;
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
import java.util.ArrayList;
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

    protected PackagingResolverService packagingResolverService() {
        return StaticContextAccessor.getBean(PackagingResolverService.class);
    }

    protected EntityReferenceResolver entityReferenceResolver() {
        return StaticContextAccessor.getBean(EntityReferenceResolver.class);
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

        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService().resolve(context, header.getTransaction(), record);
        if (packagingError != null) {
            handleInfoMessages(showError, infoMessages, checkId, "itemPackagingId", packagingError);
            return;
        }

        // Resolve source location
        LocationDetails sourceDetails = new LocationDetails();
        resolveAndValidateLocation(
                context, record.getLocationCode(), true, checkId,
                refResponse, showError, infoMessages, sourceDetails
        );

        // Set resolved source fields on record
        if (sourceDetails.getWarehouseCode() != null) {
            record.setSiteCode(sourceDetails.getSiteCode());
            record.setWarehouseCode(sourceDetails.getWarehouseCode());
            record.setLocationCode(sourceDetails.getLocationCode());
            record.setLocationType(sourceDetails.getLocationType());
        }
        entityReferenceResolver().resolve(record, refResponse);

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
        resolveAndValidateLocation(
                context, targetLocationCode, false, checkId,
                refResponse, showError, infoMessages, targetDetails
        );

        // Validate: No transfer from warehouse to location or vice versa
        if (sourceDetails.getWarehouseCode() != null && targetDetails.getWarehouseCode() != null) {
            boolean isSourceWarehouse = Objects.equals(sourceDetails.getWarehouseCode(), sourceDetails.getLocationCode());
            boolean isTargetWarehouse = Objects.equals(targetDetails.getWarehouseCode(), targetDetails.getLocationCode());
            if (isSourceWarehouse != isTargetWarehouse) {
                handleInfoMessages(showError, infoMessages, checkId, "location",
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type);
                return;
            }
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
            targetTransaction.setItemPackagingId(srcTransaction.getItemPackagingId());
            targetTransaction.setPackagingCode(srcTransaction.getPackagingCode());
            targetTransaction.setPackagingBarcode(srcTransaction.getPackagingBarcode());
            targetTransaction.setPackagingSelectionSource(srcTransaction.getPackagingSelectionSource());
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
        if (targetDetails.getWarehouseCode() != null) {
            targetTransaction.setSiteCode(targetDetails.getSiteCode());
            targetTransaction.setWarehouseCode(targetDetails.getWarehouseCode());
            targetTransaction.setLocationCode(targetDetails.getLocationCode());
            targetTransaction.setLocationType(targetDetails.getLocationType());
        }
        entityReferenceResolver().resolve(targetTransaction, refResponse);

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

        List<LotTransactionDTO> lotTransactionsToProcess = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(record.getLotTransactions())) {
            lotTransactionsToProcess.addAll(record.getLotTransactions());
        } else if (ObjectUtils.isNotEmpty(record.getLotCode()) || record.getLotId() != null) {
            LotTransactionDTO flatLotTx = new LotTransactionDTO();
            flatLotTx.setLotCode(record.getLotCode());
            flatLotTx.setLotId(record.getLotId());
            flatLotTx.setQuantity(record.getQuantity());
            flatLotTx.setUnit(record.getUnit());
            flatLotTx.setUnitCost(record.getUnitCost());

            LotTransactionTransferDTO transferDTO = null;
            if (record.getData() != null) {
                Object transferObj = record.getData().get("lotTransactionTransferDTO");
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
                        .locationCode(targetDetails.getLocationCode())
                        .locationId(targetDetails.getLocationId())
                        .siteCode(targetDetails.getSiteCode())
                        .siteId(targetDetails.getSiteId())
                        .warehouseCode(targetDetails.getWarehouseCode())
                        .warehouseId(targetDetails.getWarehouseId())
                        .unit(record.getUnit())
                        .quantity(record.getQuantity())
                        .build();
            }
            flatLotTx.setLotTransactionTransferDTO(transferDTO);
            lotTransactionsToProcess.add(flatLotTx);
        }

        // Process lot transactions (source and target)
        if (ObjectUtils.isNotEmpty(lotTransactionsToProcess)) {
            for (LotTransactionDTO lotTx : lotTransactionsToProcess) {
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

                String resolvedSiteCode = sourceDetails.getSiteCode() != null ? sourceDetails.getSiteCode() : lotMasterDTO.getSiteCode();
                String resolvedWarehouseCode = sourceDetails.getWarehouseCode() != null ? sourceDetails.getWarehouseCode() : lotMasterDTO.getWarehouseCode();
                String resolvedLocationCode = sourceDetails.getLocationCode() != null ? sourceDetails.getLocationCode() : lotMasterDTO.getLocationCode();
                String resolvedLocationType = sourceDetails.getLocationType() != null ? sourceDetails.getLocationType() : lotMasterDTO.getLocationType();

                srcLotTx.setSiteCode(resolvedSiteCode);
                srcLotTx.setWarehouseCode(resolvedWarehouseCode);
                srcLotTx.setLocationCode(resolvedLocationCode);
                srcLotTx.setLocationType(resolvedLocationType);

                if (srcTransaction.getWarehouseCode() == null) {
                    srcTransaction.setSiteCode(resolvedSiteCode);
                    srcTransaction.setWarehouseCode(resolvedWarehouseCode);
                    srcTransaction.setLocationCode(resolvedLocationCode);
                    srcTransaction.setLocationType(resolvedLocationType);
                }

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

                String targetSiteCode = targetDetails.getSiteCode() != null ? targetDetails.getSiteCode() : (lotTx.getLotTransactionTransferDTO() != null ? lotTx.getLotTransactionTransferDTO().getSiteCode() : null);
                String targetWarehouseCode = targetDetails.getWarehouseCode() != null ? targetDetails.getWarehouseCode() : (lotTx.getLotTransactionTransferDTO() != null ? lotTx.getLotTransactionTransferDTO().getWarehouseCode() : null);
                String targetLocationCodeVal = targetDetails.getLocationCode() != null ? targetDetails.getLocationCode() : (lotTx.getLotTransactionTransferDTO() != null ? lotTx.getLotTransactionTransferDTO().getLocationCode() : null);
                String targetLocationTypeVal = targetDetails.getLocationType() != null ? targetDetails.getLocationType() : (lotTx.getLotTransactionTransferDTO() != null ? lotTx.getLotTransactionTransferDTO().getLocationType() : null);

                targetLotTx.setSiteCode(targetSiteCode);
                targetLotTx.setWarehouseCode(targetWarehouseCode);
                targetLotTx.setLocationCode(targetLocationCodeVal);
                targetLotTx.setLocationType(targetLocationTypeVal);

                SiteDTO targetSite = refResponse.getSiteDTOMap().get(targetSiteCode);
                if (targetSite != null) {
                    targetLotTx.setSiteId(targetSite.getId());
                }
                WarehouseDTO targetWarehouse = refResponse.getWarehouseDTOMap().get(targetWarehouseCode);
                if (targetWarehouse != null) {
                    targetLotTx.setWarehouseId(targetWarehouse.getId());
                }
                WarehouseLocationDTO targetLoc = refResponse.getWarehouseLocationDTOMap().get(targetLocationCodeVal);
                if (targetLoc != null) {
                    targetLotTx.setLocationId(targetLoc.getId());
                }

                if (targetTransaction.getWarehouseCode() == null) {
                    targetTransaction.setSiteCode(targetSiteCode);
                    targetTransaction.setWarehouseCode(targetWarehouseCode);
                    targetTransaction.setLocationCode(targetLocationCodeVal);
                    targetTransaction.setLocationType(targetLocationTypeVal);
                    if (targetSite != null) {
                        targetTransaction.setSiteId(targetSite.getId());
                    }
                    if (targetWarehouse != null) {
                        targetTransaction.setWarehouseId(targetWarehouse.getId());
                    }
                    if (targetLoc != null) {
                        targetTransaction.setLocationId(targetLoc.getId());
                    }
                }

                // Set lotTransactionTransferDTO on source lot transaction for FE alignment
                LotTransactionTransferDTO lotTransferDTO = LotTransactionTransferDTO.builder()
                        .id(targetLotTx.getId())
                        .refCode(finalTransferCode)
                        .refType(ApplicationConstants.TransferType.TARGET.getValue())
                        .siteCode(targetSiteCode)
                        .warehouseCode(targetWarehouseCode)
                        .locationCode(targetLocationCodeVal)
                        .locationType(targetLocationTypeVal)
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

        if (ObjectUtils.isEmpty(locationCode)) {
            return null;
        }

        InvTransactionDTO tempTx = new InvTransactionDTO();
        tempTx.setLocationCode(locationCode);

        ValidateUtils.resolveWarehouseOrLocation(
                context, tempTx, refResponse, showError, infoMessages, checkId, locationField, null
        );

        if (tempTx.getWarehouseCode() == null) {
            return null;
        }

        targetDetails.setWarehouseCode(tempTx.getWarehouseCode());
        targetDetails.setLocationCode(tempTx.getLocationCode());
        targetDetails.setLocationType(tempTx.getLocationType());
        targetDetails.setSiteCode(tempTx.getSiteCode());

        return tempTx.getWarehouseCode();
    }

}
