package com.xdp.inv.handler.transaction.business;

import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Component
public class GRTransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final GRTransactionHandler handler;

    public GRTransactionBusiness(GRTransactionHandler handler) {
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

        ItemDTO itemDTO = refResponse.getItemDTOMap().get(itemId);
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found
            );
        }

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

        record.setItemCode(itemDTO.getCode());

        InvTransactionDTO transaction = refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(transaction)) {
            record.setCode(handler.generateCode(context, header));
            record.setSiteId(header.getSiteId());
            record.setInvHeaderId(header.getId());

            transaction = InvTransactionDTO.create(context, record);
        } else {
            transaction.update(context, record);
        }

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