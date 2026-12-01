package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
public class GRPOTransactionHandler extends BaseGRTransactionHandler {

    private final GrPoRefService references;

    public GRPOTransactionHandler(GrPoRefService references) {
        this.references = references;
    }

    @Override
    @Transactional
    public Map<Long, List<InfoMessageDTO>> processSave(
            RequestContext context, InvHeader header, TransactionRequest<InvTransactionDTO> request
    ) {
        references.lock(context);
        return super.processSave(context, header, request);
    }

    @Override
    protected void validateBeforeCommit(RequestContext context, Connection connection, InvHeader header,
                                        RefTransactionResponse response, Set<Long> deleteIds) throws Exception {
        references.validate(connection, context, header, references.receiptLines(connection, context, header));
    }

    @Override
    protected void persistAll(RequestContext context, InvHeader header, RefTransactionResponse response,
                              Set<Long> deleteIds) {
        // Tận dụng nguồn và Item đã nạp trước vòng business; không gọi PO/MD theo từng dòng.
        references.captureReceiptOrderQuantities(context, header,
                response.getInvTransactionDTOMap().values(), response.getGrPoSources(),
                response.getItemDTOByIdMap());
        super.persistAll(context, header, response, deleteIds);
    }

    @Autowired
    SharedGrTransactionAPI sharedGrTransactionAPI;

    public String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    public List<String> getTypes() {
        return List.of(TransactionType.GR_PO.getValue());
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
        });

        List<GrTransactionDTO> grTransactions = sharedGrTransactionAPI.getByCodes(context, refCodes);

        if (ObjectUtils.isNotEmpty(grTransactions)) {
            for (GrTransactionDTO dto : grTransactions) {
                String code = dto.getCode();
                if (code == null) {
                    continue;
                }
                refResponse.getGrPoSources().put(dto.getId(), dto);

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
            }
        }
    }

    @Override
    protected void postPersist(RequestContext context, Connection connection, RefTransactionResponse refResponse) throws
            Exception {

    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRPOTransactionBusiness(this);
    }

}
