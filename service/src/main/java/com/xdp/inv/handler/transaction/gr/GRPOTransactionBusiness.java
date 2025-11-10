package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Component
public class GRPOTransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final GRPOTransactionHandler handler;

    public GRPOTransactionBusiness(GRPOTransactionHandler handler) {
        this.handler = handler;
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
        Long locationId = record.getLocationId();
        double quantity = record.getQuantity();

        Long oldItemId = null;
        String oldUnit = null;
        double oldQuantity = 0.0;

        ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemId, new ItemDTO());
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found
            );
        }
        record.setItemCode(itemDTO.getCode());

        if (ObjectUtils.isNotEmpty(locationId) && ObjectUtils.isEmpty(record.getLocationCode())) {
            WarehouseDTO location = refResponse.getWarehouseDTOMap().get(locationId);
            if (ObjectUtils.isNotEmpty(location)) {
                String pathCode = Optional.ofNullable(location.getPathCode()).orElse("");
                String locationCode = pathCode.isEmpty()
                        ? location.getCode()
                        : pathCode + "||" + location.getCode();
                record.setLocationCode(locationCode);
            }
        }

        InvTransactionDTO transaction = refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(transaction)) {
            record.setCode(handler.generateCode(context, header));
            record.setSiteId(header.getSiteId());
            record.setInvHeaderId(header.getId());

            transaction = InvTransactionDTO.create(context, record);
        } else {
            oldItemId = transaction.getItemId();
            oldQuantity = transaction.getQuantity();
            oldUnit = transaction.getUnit();

            transaction.update(context, record);
        }

        String refCode = record.getRefCode();
        BaseTransactionDTO baseDTO = refResponse.getBaseTransactionDTOMap().getOrDefault(refCode, new BaseTransactionDTO());
        String grUnit = baseDTO.getUnit();
        double grQuantity = baseDTO.getQuantity();
        Long grItemId = baseDTO.getItemId();

        ItemDTO grItemDTO = refResponse.getItemDTOMap().get(grItemId);
        double baseGrQuantity = BaseTransactionHandler.convertToBaseQuantity(grItemDTO, grUnit, grQuantity);

        ItemDTO oldItemDTO = refResponse.getItemDTOMap().get(oldItemId);
        double baseOldQuantity = BaseTransactionHandler.convertToBaseQuantity(oldItemDTO, oldUnit, oldQuantity);

        double baseNewQuantity = BaseTransactionHandler.convertToBaseQuantity(itemDTO, record.getUnit(), quantity);

        // Xu ly Update Quantity cho Lenh nhap kho GR
        ValidateUtils.validateAndUpdateQuantity(
                showError,
                infoMessages,
                id,
                refCode,
                baseNewQuantity,
                baseOldQuantity,
                baseGrQuantity,
                refResponse.getUpdateQuantityOtherMap(),
                refResponse.getUpdateOtherByMap(),
                ApplicationConstants.ValidationCode.transaction_validate_check_value_gr_quantity_exceed
        );

        // Cap nhap du lieu giao dich
        refResponse.getInvTransactionDTOMap().put(transaction.getId(), transaction);
    }

    @Override
    public void processDelete(
            RequestContext context,
            InvHeader header,
            Set<Long> deleteIds,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(deleteIds)) return;
    }

}