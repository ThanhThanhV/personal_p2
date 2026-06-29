package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class BaseGITransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    protected abstract void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO inputDTO,
            InvTransactionDTO outputDTO,
            RefTransactionResponse refResponse,
            boolean ignoreUpdate,
            BigDecimal baseQuantity,
            String baseUnit,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    protected ItemWarehouseService itemWarehouseService() {
        return StaticContextAccessor.getBean(ItemWarehouseService.class);
    }

    protected InvAccountingService invAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
    }

    protected LotService lotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    protected ItemExchangeService itemExchangeService() {
        return StaticContextAccessor.getBean(ItemExchangeService.class);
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
        // Co the lay configWarehouse tu record neu can
        String configWarehouse;
        Long id = record.getId();
        Long checkId = record.getCheckId();
        String itemCode = record.getItemCode();
        String locationCode = record.getLocationCode();
        BigDecimal quantity = record.getQuantity();

        BigDecimal oldQuantity = BigDecimal.ZERO;
        String oldUnit = null;
        String oldItemCode = null;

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

        String pricingMethod = itemDTO.getPricingMethod();
        record.setPricingMethod(pricingMethod);

        // Resolve siteCode and lotCode
        SiteDTO siteDTO = refResponse.getSiteDTOMap().get(record.getSiteCode());
        if (siteDTO != null) {
            record.setSiteCode(siteDTO.getCode());
        }
        if (record.getLotCode() != null) {
            LotMasterDTO lotDTO = refResponse.getLotMasterDTOMap().get(record.getLotCode());
            if (lotDTO != null) {
                record.setLotCode(lotDTO.getCode());
            }
        }

        boolean isMethodLot = Objects.equals(pricingMethod, ApplicationConstants.PricingMethod.LOT.name());
        boolean ignoreUpdateLot = false;

        String warehouseCode = null;
        if (ObjectUtils.isEmpty(locationCode)) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
        } else {
            WarehouseLocationDTO location = refResponse.getWarehouseLocationDTOMap().get(locationCode);
            if (ObjectUtils.isNotEmpty(location)) {
                locationCode = location.getWarehouseCode();
                if (Boolean.FALSE.equals(location.getIsLeaf())) {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                }
                record.setLocationType(location.getType());
                record.setLocationCode(location.getCode());
            } else {
                WarehouseDTO warehouse = refResponse.getWarehouseDTOMap().get(locationCode);
                if (warehouse != null && ObjectUtils.isNotEmpty(warehouse.getId())) {
                    locationCode = warehouse.getCode();
                    record.setLocationCode(locationCode);
                    record.setLocationType(warehouse.getType());
                } else {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                }
            }
            record.setWarehouseCode(warehouseCode);
        }

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseCode, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getId())) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
        } else {
            record.setWarehouseCode(warehouseDTO.getCode());
        }

        configWarehouse = warehouseDTO.getMaxLocationType();

        if (ObjectUtils.isNotEmpty(configWarehouse)) {
            boolean isSameLocation = Objects.equals(locationCode, warehouseCode);
            String targetType = "";
            if (isSameLocation) {
                targetType = warehouseDTO.getType();
            } else {
                WarehouseLocationDTO locationDTO = refResponse.getWarehouseLocationDTOMap().get(locationCode);
                if (locationDTO != null) {
                    targetType = locationDTO.getType();
                }
            }

            String field = isSameLocation ? "warehouse" : "location";

            if (!configWarehouse.equalsIgnoreCase(targetType)) {
                handleInfoMessages(
                        showError, infoMessages, checkId, field,
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                        configWarehouse
                );
            }
        }

        InvTransactionDTO transaction = refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(transaction)) {
            // record.setCode(generateCode(context, header));
            record.setInvHeaderId(header.getId());
            transaction = InvTransactionDTO.create(context, header.getTransaction(), record);
        } else {
            String oldKey = buildGITransactionKey(transaction);
            String newKey = buildGITransactionKey(record);
            ignoreUpdateLot = oldKey.equals(newKey) && ObjectUtils.isEmpty(record.getLotMasterDTOs());

            oldQuantity = transaction.getQuantity();
            oldUnit = transaction.getUnit();
            oldItemCode = transaction.getItemCode();
            transaction.update(context, header.getTransaction(), record);
        }

        transaction.setCheckId(checkId);

        // Neu chi thay doi don gia ma khong doi so luong thi k can xu ly
        if (Objects.equals(record.getQuantity(), transaction.getQuantity())
                && !Objects.equals(record.getUnitCost(), transaction.getUnitCost())) {
            return;
        }

        // Quy doi sang don vi co ban
        BigDecimal baseQuantity = Optional.ofNullable(record.getQuantity()).orElse(BigDecimal.ZERO);
        String baseUnit = record.getUnit();
        if (!Objects.equals(record.getUnit(), itemDTO.getUnit()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = itemExchangeService()
                    .convertQuantity(context, record.getItemCode(), record.getUnit(), itemDTO.getUnit(), record.getQuantity());
            baseUnit = itemDTO.getUnit();
        }
        transaction.setUnitBase(baseUnit);
        transaction.setBaseQuantity(baseQuantity);

        if (ObjectUtils.isNotEmpty(quantity)
                && (ObjectUtils.isEmpty(baseQuantity)
                || baseQuantity.compareTo(BigDecimal.ZERO) <= 0)) {

            handleInfoMessages(
                    showError,
                    infoMessages,
                    checkId,
                    "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity
            );
        }

        // Ghi nhan id de thuc hien xoa lot transaction (Khi cap nhap)
        if (!transaction.isNew() && !ignoreUpdateLot) {
            refResponse.getDeleteTransactionIds().add(transaction.getId());
            // Thuc hien tru vao kho
            // ItemWarehouseService.adjustItemWarehouseDTO(refResponse.getItemWarehouseDTOMap(), refResponse.getLotAvailableKeyByMap());
        }

        // Xu ly lo (Thay doi thong tin khi cap nhap thi moi xu ly lai LOT)
        if (isMethodLot) {
            if (!ignoreUpdateLot) {
                lotService().processUpdateLot(context, showError, infoMessages, baseQuantity, baseUnit,
                        header, transaction, record.getLotMasterDTOs(), refResponse);
            }
        } else {
            BigDecimal remainQuantity = lotService().processUpdateLot(context, showError, infoMessages,
                    transaction, pricingMethod, baseQuantity, header, refResponse);
            if (remainQuantity.compareTo(BigDecimal.ZERO) > 0) {
                handleInfoMessages(showError, infoMessages, id, "remainQuantity",
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }
        }

        // Xu ly tai khoan
        invAccountingService().processInvAccounting(context, header, transaction, refResponse);

        // Goi hook de lop con xu ly them
        afterProcess(
                context, showError, record, transaction, refResponse, ignoreUpdateLot, baseQuantity, baseUnit,
                oldQuantity, oldUnit, oldItemCode, infoMessages
        );

        // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
        refResponse.getInvTransactionDTOMap().put(transaction.getId(), transaction);

        // Cong lai so tien
        BigDecimal totalAmount = Optional.ofNullable(transaction.getTotalAmount()).orElse(BigDecimal.ZERO);
        refResponse.setTotalAmount(refResponse.getTotalAmount().add(totalAmount));
    }

    protected abstract String generateCode(RequestContext context, InvHeader header);

}
