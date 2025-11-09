package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Component
public class GITransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final GITransactionHandler handler;

    @Autowired
    private LotService lotService;

    @Autowired
    private ItemWarehouseService itemWarehouseService;

    @Autowired
    private ItemExchangeService itemExchangeService;

    public GITransactionBusiness(GITransactionHandler handler) {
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
        Long warehouseId = record.getWarehouseId();
        double oldQuantity = 0.0;

        ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemId, new ItemDTO());
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found
            );
        }
        record.setItemCode(itemDTO.getCode());

        String pricingMethod = itemDTO.getPricingMethod();
        boolean isMethodLot = Objects.equals(pricingMethod, ApplicationConstants.PricingMethod.LOT.name());

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseId, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found
            );
        }

        InvTransactionDTO transaction = refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(transaction)) {
            record.setCode(handler.generateCode(context, header));
            record.setSiteId(header.getSiteId());
            record.setInvHeaderId(header.getId());

            transaction = InvTransactionDTO.create(context, record);
        } else {
            oldQuantity = transaction.getQuantity();
            transaction.update(context, record);

        }

        // Xu ly phuong phap tinh gia danh cho Xuat hang
        if (Objects.equals(record.getQuantity(), transaction.getQuantity())
                && !Objects.equals(record.getUnitCost(), transaction.getUnitCost())) {
            return;
        }

        Double baseQuantity = record.getQuantity();
        String baseUnit = record.getUnit();
        if (ObjectUtils.isNotEmpty(record.getUnit())
                && ObjectUtils.isNotEmpty(itemDTO.getUnit())
                && !Objects.equals(record.getUnit(), itemDTO.getUnit())
        ) {
            baseQuantity = itemExchangeService.convertQuantity(context, record.getItemId(), record.getUnit(), itemDTO.getUnit(), record.getQuantity());
            baseUnit = itemDTO.getUnit();

            if (ObjectUtils.isEmpty(baseQuantity) || baseQuantity <= 0) {
                handleInfoMessages(
                        showError, infoMessages, id, "quantity",
                        ApplicationConstants.ValidationCode.request_invalid
                );
            }
        }

        // Xu ly theo phuong thuc Dich danh
        if (isMethodLot) {
            lotService.processUpdateLot(
                    context, showError, infoMessages, baseQuantity, baseUnit,
                    header, transaction, record.getLotMasterDTOs(), refResponse
            );
        } else {
            double remainQuantity = lotService.processUpdateLot(
                    context, showError, infoMessages, record, pricingMethod,
                    baseQuantity, header, refResponse
            );

            if (remainQuantity > 0) {
                handleInfoMessages(
                        showError, infoMessages, id, "remainQuantity",
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                );
            }
        }

        // Cap nhap so luong kho
        itemWarehouseService.updateWarehouseQuantity(
                context, showError, infoMessages, refResponse.getItemWarehouseDTOMap(),
                record, baseUnit, baseQuantity, oldQuantity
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