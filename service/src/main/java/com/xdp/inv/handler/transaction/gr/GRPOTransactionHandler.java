package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.service.WarehouseService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
public class GRPOTransactionHandler extends BaseGRTransactionHandler {


    final LotTransactionRepo lotTransactionRepo;
    final SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    public GRPOTransactionHandler(
            TenantManager tenantManager,
            InvHeaderCustomRepo invHeaderCustomRepo,
            InvTransactionRepo invTransactionRepo,
            InvAccountingRepo invAccountingRepo,
            WarehouseService warehouseService,
            DataSource dataSource, LotTransactionRepo lotTransactionRepo,
            SharedGrTransactionAPI sharedGrTransactionAPI
    ) {
        super(tenantManager, invHeaderCustomRepo, invTransactionRepo, invAccountingRepo, warehouseService, dataSource);
        this.lotTransactionRepo = lotTransactionRepo;
        this.sharedGrTransactionAPI = sharedGrTransactionAPI;
    }

    public String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    public List<String> getTypes() {
        return List.of("GR-PO");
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

            // ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(transactionDTO.getItemId(), new ItemDTO());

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
                    Long itemId = transactionDTO.getItemId();

                    ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemId, new ItemDTO());

                    // Quy doi so luong
                    Double baseQuantity = convertAndValidateQuantity(transactionDTO, itemDTO, showError, infoMessages);
                    if (baseQuantity != null && ObjectUtils.isNotEmpty(refCode)) {
                        refResponse.getUpdateQuantityOtherMap().merge(refCode, baseQuantity, Double::sum);
                    }
                });*/

        List<GrTransactionDTO> grTransactions =
                sharedGrTransactionAPI.getByCodes(context.getCompanyId(), context.getRequester(), refCodes);

        if (ObjectUtils.isNotEmpty(grTransactions)) {
            for (GrTransactionDTO dto : grTransactions) {
                String code = dto.getCode();
                if (code == null) continue;

                BaseTransactionDTO baseDT0 = BaseTransactionDTO
                        .builder()
                        .itemId(dto.getItemId())
                        .unit(dto.getUnit())
                        .quantity(dto.getQuantity())
                        .refHeaderCode(dto.getGrHeaderCode())
                        .refCode(dto.getCode())
                        .refId(dto.getId())
                        .build();
                refResponse.getBaseTransactionDTOMap().put(code, baseDT0);

                /*ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                        .itemId(dto.getItemId())
                        .unit(dto.getUnit())
                        .quantity(dto.getQuantity())
                        .build();
                refResponse.getItemBaseDTOMap().put(code, itemBaseDTO);*/
            }
        }
    }

    @Override
    protected void postPersist(RequestContext context, Connection connection, BusinessTransactionResponse response) throws Exception {
        /*if (ObjectUtils.isNotEmpty(response.getUpdateOtherByMap())) {
            Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(
                    response.getUpdateOtherByMap(), response.getItemBaseDTOMap(), response.getItemDTOMap()
            );
            sharedGrTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
        }*/
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRPOTransactionBusiness(this);
    }

}