package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_so.sdk.api.SharedDoTransactionAPI;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
public class GISOTransactionHandler extends BaseGITransactionHandler {

    @Autowired
    private SharedDoTransactionAPI sharedDoTransactionAPI;

    public String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    public List<String> getTypes() {
        return List.of(ApplicationConstants.TransactionType.GI_SO.getValue());
    }

    @Override
    protected void enrichOtherReferences(
            RequestContext context,
            boolean showError,
            InvHeader invHeader,
            IdCollector idCollector,
            RefTransactionResponse refResponse,
            List<InvTransactionDTO> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(records)) {
            return;
        }

        Set<String> refCodes = idCollector.getRefCodes();

        // Lay du lieu hien tai
        Map<Long, InvTransactionDTO> invTransactionByMap = refResponse.getInvTransactionDTOMap();
        invTransactionByMap.forEach((id, transactionDTO) -> {
            String refCode = transactionDTO.getRefCode();
            if (ObjectUtils.isNotEmpty(refCode)) {
                refCodes.add(refCode);
            }

            // ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(transactionDTO.getItemCode(), new ItemDTO());

            // Quy doi so luong
            /*Double baseQuantity = convertAndValidateQuantity(transactionDTO, itemDTO, showError, infoMessages);
            if (baseQuantity != null && ObjectUtils.isNotEmpty(refCode)) {
                refResponse.getUpdateQuantityOtherMap().merge(refCode, baseQuantity, Double::sum);
            }*/
        });

        // Du lieu o noi khac neu la GI
        /*invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), refCodes, invHeader.getId())
                .forEach(transactionDTO -> {
                    String refCode = transactionDTO.getRefCode();
                    Long itemId = transactionDTO.getItemCode();

                    ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemId, new ItemDTO());

                    // Quy doi so luong
                    Double baseQuantity = convertAndValidateQuantity(transactionDTO, itemDTO, showError, infoMessages);
                    if (baseQuantity != null && ObjectUtils.isNotEmpty(refCode)) {
                        refResponse.getUpdateQuantityOtherMap().merge(refCode, baseQuantity, Double::sum);
                    }
                });*/

        List<DoTransactionDTO> doTransactions = sharedDoTransactionAPI.getByCodes(context, refCodes);

        if (ObjectUtils.isNotEmpty(doTransactions)) {
            for (DoTransactionDTO dto : doTransactions) {
                String code = dto.getCode();
                if (code == null) continue;

                BaseTransactionDTO baseDT0 = BaseTransactionDTO
                        .builder()
                        .itemId(dto.getItemId())
                        .itemCode(dto.getItemCode())
                        .siteId(dto.getSiteId())
                        .siteCode(dto.getSiteCode())
                        .warehouseId(dto.getWarehouseId())
                        .warehouseCode(dto.getWarehouseCode())
                        .unit(dto.getUnit())
                        .quantity(dto.getQuantity())
                        .refHeaderCode(dto.getHeaderCode())
                        .refCode(dto.getCode())
                        .refId(dto.getId())
                        .build();
                refResponse.getBaseTransactionDTOMap().put(code, baseDT0);

                /*ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                        .itemId(dto.getItemCode())
                        .unit(dto.getUnit())
                        .quantity(dto.getQuantity())
                        .build();
                refResponse.getItemBaseDTOMap().put(code, itemBaseDTO);*/
            }
        }
    }

    @Override
    protected void postPersist(RequestContext context, Connection connection, RefTransactionResponse refResponse) throws Exception {
        /*if (ObjectUtils.isNotEmpty(response.getUpdateOtherByMap())) {
            Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(
                    refResponse.getUpdateOtherByMap(), refResponse.getItemBaseDTOMap(), refResponse.getItemDTOMap()
            );
            sharedDoTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
        }*/
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GISOTransactionBusiness(this);
    }

}
