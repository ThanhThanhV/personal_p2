package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.*;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class BaseGRTransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    protected abstract void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO inputDTO,
            InvTransactionDTO outputDTO,
            RefTransactionResponse refResponse,
            ItemDTO itemDTO,
            double oldQuantity,
            String oldUnit,
            Long oldItemId,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    protected InvAccountingService invAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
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
        Long itemId = record.getItemId();
        Long locationId = record.getLocationId();
        Double quantity = record.getQuantity();

        if (ObjectUtils.isEmpty(quantity)) {
            return;
        }

        Long oldItemId = null;
        String oldUnit = null;
        double oldQuantity = 0.0;

        ItemDTO itemDTO = refResponse.getItemDTOMap().get(itemId);
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found
            );
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_check_with_stock);
            return;
        }
        record.setItemCode(itemDTO.getCode());
        record.setPricingMethod(itemDTO.getPricingMethod());

        // Resolve siteCode and lotCode
        SiteDTO siteDTO = refResponse.getSiteDTOMap().get(record.getSiteId());
        if (siteDTO != null) {
            record.setSiteCode(siteDTO.getCode());
        }
        if (record.getLotId() != null) {
            LotMasterDTO lotDTO = refResponse.getLotMasterDTOMap().get(record.getLotId());
            if (lotDTO != null) {
                record.setLotCode(lotDTO.getCode());
            }
        }

        Long warehouseId = null;
        if (ObjectUtils.isEmpty(locationId)) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
        } else {
            WarehouseLocationDTO location = refResponse.getWarehouseLocationDTOMap().get(locationId);
            if (ObjectUtils.isNotEmpty(location)) {
                warehouseId = location.getWarehouseId();
                if (Boolean.FALSE.equals(location.getIsLeaf())) {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                }
                record.setLocationType(location.getType());
                record.setLocationCode(location.getCode());
            } else {
                WarehouseDTO warehouse = refResponse.getWarehouseDTOMap().get(locationId);
                if (warehouse != null && ObjectUtils.isNotEmpty(warehouse.getId())) {
                    warehouseId = warehouse.getId();
                    record.setLocationId(warehouseId);
                    record.setLocationCode(warehouse.getCode());
                    record.setLocationType(warehouse.getType());
                } else {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                }
            }
            record.setWarehouseId(warehouseId);
        }

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseId, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getId())) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
        } else {
            record.setWarehouseCode(warehouseDTO.getCode());
        }

        configWarehouse = warehouseDTO.getMaxLocationType();

        if (ObjectUtils.isNotEmpty(configWarehouse)) {
            boolean isSameLocation = Objects.equals(locationId, warehouseId);
            String targetType = "";
            if (isSameLocation) {
                targetType = warehouseDTO.getType();
            } else {
                WarehouseLocationDTO locationDTO = refResponse.getWarehouseLocationDTOMap().get(locationId);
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
            oldItemId = transaction.getItemId();
            oldQuantity = transaction.getQuantity();
            oldUnit = transaction.getUnit();

            transaction.update(context, header.getTransaction(), record);
        }
        transaction.setCheckId(checkId);

        if (ObjectUtils.isEmpty(transaction.getWarehouseId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_code_required
            );
        }

        // Xu ly tai khoan
        invAccountingService().processInvAccounting(context, header, transaction, refResponse);

        // Goi hook de lop con xu ly them
        afterProcess(
                context, showError, record, transaction, refResponse, itemDTO,
                oldQuantity, oldUnit, oldItemId, infoMessages
        );

        // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
        refResponse.getInvTransactionDTOMap().put(transaction.getId(), transaction);

        // Cong lai so tien
        BigDecimal totalAmount = Optional.ofNullable(transaction.getTotalAmount()).orElse(BigDecimal.ZERO);
        refResponse.setTotalAmount(refResponse.getTotalAmount().add(totalAmount));
    }

    protected abstract String generateCode(RequestContext context, InvHeader header);

}
