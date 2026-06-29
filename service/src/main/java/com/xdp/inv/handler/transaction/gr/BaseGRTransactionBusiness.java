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
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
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
        String itemCode = record.getItemCode();
        String locationCode = record.getLocationCode();
        BigDecimal quantity = record.getQuantity();

        if (ObjectUtils.isEmpty(quantity)) {
            return;
        }

        String oldItemCode = null;
        String oldUnit = null;
        BigDecimal oldQuantity = BigDecimal.ZERO;

        ItemDTO itemDTO = refResponse.getItemDTOMap().get(itemCode);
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

        String warehouseCode = null;
        if (ObjectUtils.isEmpty(locationCode)) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
        } else {
            WarehouseLocationDTO location = refResponse.getWarehouseLocationDTOMap().get(locationCode);
            if (ObjectUtils.isNotEmpty(location)) {
                warehouseCode = location.getWarehouseCode();
                if (Boolean.FALSE.equals(location.getIsLeaf())) {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                }
                record.setLocationType(location.getType());
                record.setLocationCode(location.getCode());
            } else {
                WarehouseDTO warehouse = refResponse.getWarehouseDTOMap().get(locationCode);
                if (warehouse != null && ObjectUtils.isNotEmpty(warehouse.getCode())) {
                    warehouseCode = warehouse.getCode();
                    record.setLocationCode(warehouseCode);
                    record.setLocationType(warehouse.getType());
                } else {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                }
            }
            record.setWarehouseCode(warehouseCode);
        }

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseCode, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getCode())) {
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
            oldItemCode = transaction.getItemCode();
            oldQuantity = transaction.getQuantity();
            oldUnit = transaction.getUnit();

            transaction.update(context, header.getTransaction(), record);
        }
        transaction.setCheckId(checkId);

        if (ObjectUtils.isEmpty(transaction.getWarehouseCode())) {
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
